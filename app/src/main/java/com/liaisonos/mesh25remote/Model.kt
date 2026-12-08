package com.liaisonos.mesh25remote

// The live state a remote head shows. These mirror the Mesh25 server's
// phase-1 protocol (PLAN-socket-protocol.md): hello -> welcome -> snapshot,
// then line / roster / busy / msg events. Watch-only in this version.

enum class ConnState { Disconnected, Connecting, Connected, Refused }

// One-shot events the client emits for notifications (distinct from the live
// state StateFlows). Classified enough for the UI to honour the notify toggles.
sealed interface MeshEvent {
    data class Line(val channel: String, val who: String, val text: String, val dm: Boolean) : MeshEvent
    data class NewMail(val from: String, val subject: String) : MeshEvent
    data class Heard(val call: String) : MeshEvent
}

// A saved connection the operator can pick from a list (name + where + token),
// so station IP / token aren't retyped every time.
data class Conn(
    val name: String,
    val host: String,
    val port: Int = 25250,
    val token: String = "",
)

data class Station(
    val call: String,
    val grid: String = "",
    val comment: String = "",
    val reported: Boolean = false,   // known only through the net (not heard here)
    val qrt: Boolean = false,
    val heardMs: Long = 0L,
    val lat: Double? = null,         // position the station computed for us (authoritative)
    val lon: Double? = null,
)

data class ChatLine(
    val channel: String,             // channel key (e.g. "CQ", a room code, a DM call)
    val who: String = "",
    val text: String = "",
    val meta: String = "",
    val mine: Boolean = false,
    val system: Boolean = false,
    val seq: Int = 0,
    val day: String = "",
    val at: Long = 0L,
)

data class Busy(val state: String = "normal", val waiting: Int = 0) {
    val isBusy: Boolean get() = state.isNotEmpty() && state != "normal"
}

data class Mail(
    val from: String,
    val subject: String = "",
    val body: String = "",
    val ts: Long = 0L,
    val via: String = "",            // mailbox host it was parked through, if any
    val verification: String = "",
    val read: Boolean = false,       // read state is local to this phone
)

data class SentMail(
    val to: String,
    val id: String = "",
    val subject: String = "",
    val body: String = "",
    val ts: Long = 0L,
    val acked: Boolean = false,
    val attempts: Int = 0,
    val mesh: Boolean = false,
    val via: String = "",
    val parkHost: String = "",
)

data class ParkMail(                 // mail this station holds for someone else
    val to: String,
    val from: String = "",
    val id: String = "",
    val subject: String = "",
    val body: String = "",
    val ts: Long = 0L,
)
