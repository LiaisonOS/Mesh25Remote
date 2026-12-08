package com.liaisonos.mesh25remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

// The remote-head client. Opens a WebSocket to a Mesh25 station, performs the
// hello/welcome handshake with the token, applies the snapshot, then keeps the
// live state current from line / roster / busy / msg events. WATCH-ONLY: it
// sends nothing but the hello (protocol-level pings keep the socket alive).
class MeshClient {
    companion object {
        const val PROTO = 1
        private const val MAX_LINES = 500
    }

    private val scope = CoroutineScope(Dispatchers.IO)
    private val http = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)      // WS keep-alive; server auto-pongs
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)   // a mesh is quiet for long stretches
        .build()

    private var ws: WebSocket? = null
    private var reconnectJob: Job? = null
    private var want = false                     // operator wants to be connected
    private var host = ""; private var port = 25250; private var token = ""

    private val _state = MutableStateFlow(ConnState.Disconnected)
    val state: StateFlow<ConnState> = _state.asStateFlow()

    private val _status = MutableStateFlow("")   // station name, or a refuse reason
    val status: StateFlow<String> = _status.asStateFlow()

    private val _station = MutableStateFlow("")  // the connected station's call
    val station: StateFlow<String> = _station.asStateFlow()

    private val _selfGrid = MutableStateFlow("")  // the connected station's grid (map centre)
    val selfGrid: StateFlow<String> = _selfGrid.asStateFlow()

    private val _selfLat = MutableStateFlow<Double?>(null)  // the station's own position (ME pin)
    val selfLat: StateFlow<Double?> = _selfLat.asStateFlow()
    private val _selfLon = MutableStateFlow<Double?>(null)
    val selfLon: StateFlow<Double?> = _selfLon.asStateFlow()

    private val _selected = MutableStateFlow<String?>(null)  // current channel key
    val selected: StateFlow<String?> = _selected.asStateFlow()

    // One-shot events for notifications (buffered so a collector that is slow or
    // momentarily absent still gets them).
    private val _events = MutableSharedFlow<MeshEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<MeshEvent> = _events.asSharedFlow()

    // De-dup / first-load priming so we don't notify for the initial snapshot.
    private val knownMailKeys = HashSet<String>()
    private var mailPrimed = false
    private val knownCalls = HashSet<String>()
    private var rosterPrimed = false

    private val _stations = MutableStateFlow<List<Station>>(emptyList())
    val stations: StateFlow<List<Station>> = _stations.asStateFlow()

    private val _lines = MutableStateFlow<Map<String, List<ChatLine>>>(emptyMap())
    val lines: StateFlow<Map<String, List<ChatLine>>> = _lines.asStateFlow()

    private val _display = MutableStateFlow<Map<String, String>>(emptyMap())
    val display: StateFlow<Map<String, String>> = _display.asStateFlow()

    private val _busy = MutableStateFlow(Busy())
    val busy: StateFlow<Busy> = _busy.asStateFlow()

    private val _canTx = MutableStateFlow(false)   // did the station allow us to transmit?
    val canTx: StateFlow<Boolean> = _canTx.asStateFlow()

    // Transient one-shot messages for the UI (e.g. the station denied a send).
    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    private val _mail = MutableStateFlow<List<Mail>>(emptyList())
    val mail: StateFlow<List<Mail>> = _mail.asStateFlow()

    private val _sent = MutableStateFlow<List<SentMail>>(emptyList())
    val sent: StateFlow<List<SentMail>> = _sent.asStateFlow()

    private val _park = MutableStateFlow<List<ParkMail>>(emptyList())
    val park: StateFlow<List<ParkMail>> = _park.asStateFlow()

    // Read state is the phone's own (the station doesn't track it): a set of
    // inbox keys the viewer opened, reapplied whenever the inbox is replaced.
    private val readKeys = HashSet<String>()
    private fun mailKey(from: String, ts: Long, subject: String) = "$from|$ts|$subject"

    fun connect(host: String, port: Int, token: String) {
        this.host = host.trim(); this.port = port; this.token = token.trim().uppercase()
        want = true
        _canTx.value = false
        openNow()
    }

    // Ask the station to transmit a line (watch tool → typing head). Honoured
    // only if the station allowed remote TX; returns false if we can't send.
    fun send(to: String, text: String): Boolean {
        val w = ws ?: return false
        if (_state.value != ConnState.Connected || !_canTx.value || text.isBlank()) return false
        return w.send(
            JSONObject().put("t", "send").put("to", to).put("text", text).toString()
        )
    }

    // Ask the station to send one beacon now (same as its Beacon-now button).
    // The station uses its OWN grid + beacon text; the head carries no payload.
    // Gated by the same remote-TX opt-in as a line send (a beacon keys the radio).
    fun beaconNow(): Boolean {
        val w = ws ?: return false
        if (_state.value != ConnState.Connected || !_canTx.value) return false
        return w.send(JSONObject().put("t", "beacon").toString())
    }

    // Compose + send mail from the station (same opt-in as a line send).
    fun sendMail(to: String, subject: String, body: String, mesh: Boolean): Boolean {
        val w = ws ?: return false
        if (_state.value != ConnState.Connected || !_canTx.value || to.isBlank()) return false
        return w.send(
            JSONObject().put("t", "sendmail").put("to", to)
                .put("subject", subject).put("body", body).put("mesh", mesh).toString()
        )
    }

    // Make a channel current in the traffic view; create an empty one locally
    // if it isn't known yet (e.g. a DM opened from the map).
    fun selectChannel(key: String) {
        ensureChannel(key)
        _selected.value = key
    }

    private fun ensureChannel(key: String) {
        if (key.isBlank()) return
        if (!_lines.value.containsKey(key))
            _lines.value = LinkedHashMap(_lines.value).apply { put(key, emptyList()) }
        if (!_display.value.containsKey(key))
            _display.value = LinkedHashMap(_display.value).apply { put(key, key) }
    }

    fun disconnect() {
        want = false
        reconnectJob?.cancel()
        ws?.close(1000, "operator")
        ws = null
        _state.value = ConnState.Disconnected
    }

    private fun openNow() {
        if (host.isEmpty()) return
        _state.value = ConnState.Connecting
        _status.value = "connecting to $host:$port…"
        val req = Request.Builder().url("ws://$host:$port").build()
        ws = http.newWebSocket(req, Listener())
    }

    private fun scheduleReconnect() {
        if (!want) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(4000)
            if (want) openNow()
        }
    }

    private fun hello(): String = JSONObject()
        .put("t", "hello").put("role", "head")
        .put("app", "Mesh25 Remote").put("ver", "0.1")
        .put("proto", PROTO).put("token", token)
        .toString()

    private inner class Listener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(hello())
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val o = runCatching { JSONObject(text) }.getOrNull() ?: return
            when (o.optString("t")) {
                "welcome" -> {
                    _station.value = o.optString("call")
                    _selfGrid.value = o.optString("grid")
                    _status.value = "connected to ${o.optString("call")}" +
                        o.optString("grid").let { if (it.isNotEmpty()) " ($it)" else "" }
                    _canTx.value = o.optBoolean("tx", false)
                    _state.value = ConnState.Connected
                }
                "refuse" -> {
                    _status.value = "refused: " +
                        o.optString("say").ifEmpty { o.optString("why") }
                    _state.value = ConnState.Refused
                    want = false                 // a refuse won't fix itself (bad token/proto)
                }
                "snapshot" -> applySnapshot(o)
                "line" -> addLine(parseLine(o, o.optString("chan")))
                "roster" -> updateStations(parseStations(o.optJSONArray("stations")))
                "busy" -> _busy.value = Busy(o.optString("state", "normal"), o.optInt("waiting"))
                "msg" -> applyMsgStatus(o)
                "caps" -> _canTx.value = o.optBoolean("tx", false)   // TX allowed toggled live
                "denied" -> _notices.tryEmit(o.optString("say").ifEmpty { "Action denied by the station." })
                "mail" -> addMail(parseMailOne(o))
                "mailsync" -> {
                    setInbox(parseMailArray(o.optJSONArray("inbox")))
                    _sent.value = parseSent(o.optJSONArray("sent"))
                    _park.value = parsePark(o.optJSONArray("park"))
                }
                // "pong" and anything unknown: ignore (forward-compatible).
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            _canTx.value = false
            if (_state.value != ConnState.Refused) {
                _state.value = ConnState.Disconnected
                scheduleReconnect()
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            _canTx.value = false
            if (_state.value == ConnState.Refused) return
            _state.value = ConnState.Disconnected
            _status.value = "cannot reach $host:$port — retrying…"
            scheduleReconnect()
        }
    }

    // ---- state application ----

    private fun applySnapshot(o: JSONObject) {
        o.optString("grid").let { if (it.isNotEmpty()) _selfGrid.value = it }
        _selfLat.value = if (o.has("lat")) o.optDouble("lat") else null
        _selfLon.value = if (o.has("lon")) o.optDouble("lon") else null
        updateStations(parseStations(o.optJSONArray("stations")))
        o.optJSONObject("busy")?.let {
            _busy.value = Busy(it.optString("state", "normal"), it.optInt("waiting"))
        }
        val lineMap = LinkedHashMap<String, List<ChatLine>>()
        val disp = LinkedHashMap<String, String>()
        o.optJSONArray("channels")?.let { chans ->
            for (i in 0 until chans.length()) {
                val ch = chans.optJSONObject(i) ?: continue
                val key = ch.optString("key")
                disp[key] = ch.optString("display", key)
                val arr = ch.optJSONArray("lines")
                val list = ArrayList<ChatLine>()
                if (arr != null) for (j in 0 until arr.length())
                    arr.optJSONObject(j)?.let { list.add(parseLine(it, key)) }
                list.sortBy { it.at }        // chronological, matching the station
                lineMap[key] = list
            }
        }
        _display.value = disp
        _lines.value = lineMap
        setInbox(parseMailArray(o.optJSONArray("mail")))
        _sent.value = parseSent(o.optJSONArray("sent"))
        _park.value = parsePark(o.optJSONArray("park"))
    }

    // Replace the inbox, reapplying this phone's local read marks.
    private fun setInbox(items: List<Mail>) {
        _mail.value = items.map {
            if (mailKey(it.from, it.ts, it.subject) in readKeys) it.copy(read = true) else it
        }
        // Notify for genuinely new mail (not the first load, not already seen).
        for (m in items) {
            val k = mailKey(m.from, m.ts, m.subject)
            if (knownMailKeys.add(k) && mailPrimed && !m.read)
                _events.tryEmit(MeshEvent.NewMail(m.from, m.subject))
        }
        mailPrimed = true
    }

    private fun parseMailArray(arr: JSONArray?): List<Mail> {
        if (arr == null) return emptyList()
        val out = ArrayList<Mail>(arr.length())
        for (i in 0 until arr.length())
            arr.optJSONObject(i)?.let { out.add(parseMailOne(it)) }
        return out
    }

    private fun parseMailOne(o: JSONObject): Mail = Mail(
        from = o.optString("from"),
        subject = o.optString("subject"),
        body = o.optString("body"),
        ts = o.optLong("ts"),
        via = o.optString("via"),
        verification = o.optString("verification"),
        read = o.optBoolean("read"),
    )

    private fun parseSent(arr: JSONArray?): List<SentMail> {
        if (arr == null) return emptyList()
        val out = ArrayList<SentMail>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            out.add(SentMail(
                to = s.optString("to"), id = s.optString("id"),
                subject = s.optString("subject"), body = s.optString("body"),
                ts = s.optLong("ts"), acked = s.optBoolean("acked"),
                attempts = s.optInt("attempts"), mesh = s.optBoolean("mesh"),
                via = s.optString("via"), parkHost = s.optString("parkHost"),
            ))
        }
        return out
    }

    private fun parsePark(arr: JSONArray?): List<ParkMail> {
        if (arr == null) return emptyList()
        val out = ArrayList<ParkMail>(arr.length())
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            out.add(ParkMail(
                to = p.optString("to"), from = p.optString("from"), id = p.optString("id"),
                subject = p.optString("subject"), body = p.optString("body"), ts = p.optLong("ts"),
            ))
        }
        return out
    }

    private fun addMail(m: Mail) {
        _mail.value = listOf(m) + _mail.value       // newest first, like the station's inbox
    }

    // Read state is local to the phone; match by sender + timestamp + subject.
    fun markRead(m: Mail) {
        readKeys.add(mailKey(m.from, m.ts, m.subject))
        _mail.value = _mail.value.map {
            if (!it.read && it.from == m.from && it.ts == m.ts && it.subject == m.subject)
                it.copy(read = true) else it
        }
    }

    // Set the roster and notify for calls we hadn't seen before (not on the
    // first snapshot). "Reported" (via-the-net) entries don't count as heard.
    private fun updateStations(list: List<Station>) {
        _stations.value = list
        for (s in list) {
            if (knownCalls.add(s.call) && rosterPrimed && !s.reported)
                _events.tryEmit(MeshEvent.Heard(s.call))
        }
        rosterPrimed = true
    }

    private fun parseStations(arr: JSONArray?): List<Station> {
        if (arr == null) return emptyList()
        val out = ArrayList<Station>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            out.add(
                Station(
                    call = s.optString("call"),
                    grid = s.optString("grid"),
                    comment = s.optString("comment"),
                    reported = s.optBoolean("reported"),
                    qrt = s.optBoolean("qrt"),
                    heardMs = s.optLong("heard"),
                    lat = if (s.has("lat")) s.optDouble("lat") else null,
                    lon = if (s.has("lon")) s.optDouble("lon") else null,
                )
            )
        }
        return out
    }

    private fun parseLine(o: JSONObject, channel: String): ChatLine = ChatLine(
        channel = channel,
        who = o.optString("who"),
        text = o.optString("text"),
        meta = o.optString("meta"),
        mine = o.optBoolean("mine"),
        system = o.optBoolean("system"),
        seq = o.optInt("seq"),
        day = o.optString("day"),
        at = o.optLong("at"),
    )

    private fun addLine(line: ChatLine) {
        val map = LinkedHashMap(_lines.value)
        val list = ArrayList(map[line.channel] ?: emptyList())
        list.add(line)
        // Keep the channel in true time order (the station orders by "at"); a line
        // delivered slightly out of order then drops into its correct slot. Stable,
        // so equal timestamps keep arrival order.
        list.sortBy { it.at }
        while (list.size > MAX_LINES) list.removeAt(0)
        map[line.channel] = list
        _lines.value = map
        if (!_display.value.containsKey(line.channel)) {
            _display.value = LinkedHashMap(_display.value).apply { put(line.channel, line.channel) }
        }
        // addLine is only called for LIVE line events (the snapshot builds its map
        // directly), so this is a genuinely new, incoming line.
        if (!line.mine && !line.system && line.who.isNotEmpty()) {
            val dm = !line.channel.equals("CQ", ignoreCase = true) &&
                _stations.value.any { it.call.equals(line.channel, ignoreCase = true) }
            _events.tryEmit(MeshEvent.Line(line.channel, line.who, line.text, dm))
        }
    }

    // A DM line's delivery mark changed (⏳ / ✓ / ✗): update that line's meta.
    private fun applyMsgStatus(o: JSONObject) {
        val chan = o.optString("chan")
        val day = o.optString("day")
        val seq = o.optInt("seq")
        val status = o.optString("status")
        val map = LinkedHashMap(_lines.value)
        val list = map[chan] ?: return
        val idx = list.indexOfLast { it.mine && it.seq == seq && (day.isEmpty() || it.day == day) }
        if (idx < 0) return
        val updated = ArrayList(list)
        val cut = updated[idx].meta.substringBefore(" · ⏳").substringBefore(" · ✓").substringBefore(" · ✗")
        updated[idx] = updated[idx].copy(meta = "$cut · $status")
        map[chan] = updated
        _lines.value = map
    }
}
