package com.liaisonos.mesh25remote.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.liaisonos.mesh25remote.ChatLine
import com.liaisonos.mesh25remote.Conn
import com.liaisonos.mesh25remote.ConnState
import com.liaisonos.mesh25remote.MeshViewModel
import com.liaisonos.mesh25remote.Station

@Composable
fun MeshScreen(vm: MeshViewModel) {
    val state by vm.client.state.collectAsState()
    val status by vm.client.status.collectAsState()
    val busy by vm.client.busy.collectAsState()
    val stations by vm.client.stations.collectAsState()
    val mail by vm.client.mail.collectAsState()
    val selfCall by vm.client.station.collectAsState()
    val selfGrid by vm.client.selfGrid.collectAsState()
    val selfLat by vm.client.selfLat.collectAsState()
    val selfLon by vm.client.selfLon.collectAsState()
    val canTx by vm.client.canTx.collectAsState()

    val leftState = rememberDrawerState(if (vm.host.isBlank()) DrawerValue.Open else DrawerValue.Closed)
    val rightState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var showMap by remember { mutableStateOf(false) }
    var showMail by remember { mutableStateOf(false) }
    var mailPrefill by remember { mutableStateOf("") }

    // Transient notices from the station (e.g. a denied send), auto-dismissed.
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { vm.client.notices.collect { notice = it } }
    LaunchedEffect(notice) { if (notice != null) { delay(3500); notice = null } }

    val connected = state == ConnState.Connected
    val unread = mail.count { !it.read }

    fun openMail(to: String) { mailPrefill = to; showMail = true; scope.launch { rightState.close() } }

    Box(Modifier.fillMaxSize().background(Bg)) {
        ModalNavigationDrawer(
            drawerState = leftState,
            drawerContent = {
                ModalDrawerSheet(drawerContainerColor = DrawerBg) {
                    SettingsDrawer(vm, connected, status, onConnected = { scope.launch { leftState.close() } })
                }
            },
        ) {
            // RTL flips the inner drawer to the RIGHT edge; its content is flipped
            // back to LTR so text lays out normally.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                ModalNavigationDrawer(
                    drawerState = rightState,
                    drawerContent = {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            ModalDrawerSheet(drawerContainerColor = DrawerBg) {
                                StationsDrawer(
                                    stations, canTx,
                                    onOpenMap = { scope.launch { rightState.close() }; showMap = true },
                                    onChat = { call -> vm.client.selectChannel(call); scope.launch { rightState.close() } },
                                    onMail = { call -> openMail(call) },
                                )
                            }
                        }
                    },
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        MainView(
                            vm, state, status, busy, stations, selfCall, canTx, unread,
                            onBurger = { scope.launch { leftState.open() } },
                            onStations = { scope.launch { rightState.open() } },
                            onMail = { openMail("") },
                            onBeacon = { if (vm.beaconNow()) notice = "Beacon sent." },
                        )
                    }
                }
            }
        }

        if (showMap) {
            MapOverlay(
                stations = stations, selfGrid = selfGrid, selfLat = selfLat, selfLon = selfLon,
                canTx = canTx,
                onDm = { call -> vm.client.selectChannel(call); showMap = false },
                onClose = { showMap = false },
            )
        }
        if (showMail) {
            Box(
                Modifier.fillMaxSize().background(Bg)
                    .windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)
            ) {
                MailScreen(vm, mailPrefill) { showMail = false }
            }
        }

        notice?.let { msg ->
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Surface)
                    .border(1.dp, Accent, RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(msg, color = TextMain, fontSize = 13.sp)
            }
        }
    }
}

// ---------------------------------------------------------------- left drawer

@Composable
private fun SettingsDrawer(vm: MeshViewModel, connected: Boolean, status: String, onConnected: () -> Unit) {
    val profiles by vm.profiles.collectAsState()
    val nDm by vm.notifyDm.collectAsState()
    val nRoom by vm.notifyRoom.collectAsState()
    val nMail by vm.notifyMail.collectAsState()
    val nBeacon by vm.notifyBeacon.collectAsState()
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf(vm.host) }
    var port by remember { mutableStateOf(if (vm.port > 0) vm.port.toString() else "25250") }
    var token by remember { mutableStateOf(vm.token) }

    fun fill(c: Conn) { name = c.name; host = c.host; port = c.port.toString(); token = c.token }

    Column(
        Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        // ---- saved connections (pick one) ----
        Text("Connections", color = DrawerHead, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        if (profiles.isEmpty()) {
            Text("No saved connections yet. Fill in the fields below and tap Save.",
                color = DrawerSub, fontSize = 12.sp)
        } else {
            profiles.forEach { c ->
                SavedRow(
                    c,
                    onConnect = { fill(c); vm.connect(c.host, c.port, c.token); onConnected() },
                    onDelete = { vm.deleteProfile(c.name) },
                )
                Spacer(Modifier.height(4.dp))
            }
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = DrawerLine)
        Spacer(Modifier.height(12.dp))

        // ---- edit / add ----
        LightField(name, { name = it }, "Name (e.g. Home shack)", Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        LightField(host, { host = it }, "Station IP", Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            LightField(port, { port = it.filter(Char::isDigit).take(5) }, "Port", Modifier.width(110.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Spacer(Modifier.width(8.dp))
            LightField(token, { token = it.uppercase() }, "Token", Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text, capitalization = KeyboardCapitalization.Characters))
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { vm.saveProfile(name, host, port.toIntOrNull() ?: 25250, token) },
                enabled = name.isNotBlank() && host.isNotBlank(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = DrawerHead),
                modifier = Modifier.weight(1f),
            ) { Text("Save") }
            Spacer(Modifier.width(8.dp))
            if (!connected) {
                Button(
                    onClick = { vm.connect(host.trim(), port.toIntOrNull() ?: 25250, token.trim()); onConnected() },
                    enabled = host.isNotBlank() && token.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { Text("Connect") }
            } else {
                OutlinedButton(
                    onClick = { vm.disconnect() },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DrawerInk),
                    modifier = Modifier.weight(1f),
                ) { Text("Disconnect") }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(status.ifEmpty { "Not connected." }, color = DrawerSub, fontSize = 13.sp)

        // ---- notifications ----
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = DrawerLine)
        Spacer(Modifier.height(12.dp))
        Text("Notifications", color = DrawerHead, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.height(4.dp))
        ToggleRow("Direct messages", nDm, vm::setNotifyDm)
        ToggleRow("Rooms", nRoom, vm::setNotifyRoom)
        ToggleRow("Email", nMail, vm::setNotifyMail)
        ToggleRow("Beacons", nBeacon, vm::setNotifyBeacon)
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { vm.testNotification() },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = DrawerHead),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Test notification") }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = DrawerLine)
        Spacer(Modifier.height(12.dp))
        Text("About", color = DrawerHead, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "Mesh25 Remote is a watch head for a Mesh25 station over your LAN. " +
                "Save a connection per station; tap one to connect without retyping.",
            color = DrawerSub, fontSize = 12.sp,
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = DrawerInk, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = DrawerHead,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFFC4CAD1),
                uncheckedBorderColor = Color(0xFFC4CAD1),
            ),
        )
    }
}

@Composable
private fun SavedRow(c: Conn, onConnect: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(DrawerCard)
            .border(1.dp, DrawerLine, RoundedCornerShape(4.dp))
            .clickable { onConnect() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(c.name, color = DrawerCall, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text("${c.host}:${c.port}", color = DrawerSub, fontSize = 12.sp)
        }
        Text("✕", color = DrawerSub, fontSize = 16.sp,
            modifier = Modifier.clip(CircleShape).clickable { onDelete() }.padding(8.dp))
    }
}

@Composable
private fun LightField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange,
        label = { Text(label) }, singleLine = true,
        keyboardOptions = keyboardOptions,
        modifier = modifier,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = DrawerInk, unfocusedTextColor = DrawerInk,
            focusedContainerColor = DrawerCard, unfocusedContainerColor = DrawerCard,
            cursorColor = DrawerHead,
            focusedBorderColor = DrawerHead, unfocusedBorderColor = DrawerLine,
            focusedLabelColor = DrawerHead, unfocusedLabelColor = DrawerSub,
        ),
    )
}

// --------------------------------------------------------------- right drawer

@Composable
private fun StationsDrawer(
    stations: List<Station>,
    canTx: Boolean,
    onOpenMap: () -> Unit,
    onChat: (String) -> Unit,
    onMail: (String) -> Unit,
) {
    Column(Modifier.fillMaxHeight().padding(16.dp)) {
        Text("Stations on air (${stations.size})",
            color = DrawerHead, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(10.dp))
        Button(onClick = onOpenMap, modifier = Modifier.fillMaxWidth()) { Text("Open map") }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = DrawerLine)
        Spacer(Modifier.height(8.dp))
        if (stations.isEmpty()) {
            Text("No stations heard yet.", color = DrawerSub, fontSize = 13.sp)
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(stations.sortedByDescending { it.heardMs }) { s ->
                    StationCard(s, canTx, onChat, onMail)
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun StationCard(s: Station, canTx: Boolean, onChat: (String) -> Unit, onMail: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(DrawerCard, RoundedCornerShape(4.dp))
            .border(1.dp, DrawerLine, RoundedCornerShape(4.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(s.call, color = DrawerCall, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            val detail = buildString {
                if (s.grid.isNotEmpty()) append(s.grid)
                if (s.comment.isNotEmpty()) append(if (isEmpty()) s.comment else "  ·  ${s.comment}")
                if (s.reported) append(if (isEmpty()) "via the net" else "  ·  via the net")
                if (s.qrt) append("  ·  QRT")
                val age = ageText(s.heardMs)
                if (age.isNotEmpty()) append(if (isEmpty()) age else "  ·  $age")
            }
            if (detail.isNotEmpty()) Text(detail, color = DrawerSub, fontSize = 12.sp)
        }
        if (canTx) {
            OutlineAction("Chat", DrawerCall) { onChat(s.call) }
            Spacer(Modifier.width(6.dp))
            OutlineAction("Mail", DrawerHead) { onMail(s.call) }
        }
    }
}

@Composable
private fun OutlineAction(label: String, tint: Color, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = tint),
    ) { Text(label, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
}

// ----------------------------------------------------------------- main view

@Composable
private fun MainView(
    vm: MeshViewModel,
    state: ConnState,
    status: String,
    busy: com.liaisonos.mesh25remote.Busy,
    stations: List<Station>,
    selfCall: String,
    canTx: Boolean,
    unread: Int,
    onBurger: () -> Unit,
    onStations: () -> Unit,
    onMail: () -> Unit,
    onBeacon: () -> Unit,
) {
    val connected = state == ConnState.Connected
    Column(
        Modifier.fillMaxSize().background(Bg)
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)
    ) {
        // ---- top bar ----
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BurgerIcon(onBurger)
            Text("Mesh25 Remote", color = Accent, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(start = 8.dp))
            // Beacon-now, left of the mail button — only when the station lets us key the radio.
            if (connected && canTx) {
                BeaconIcon(onBeacon)
                Spacer(Modifier.width(8.dp))
            }
            EnvelopeIcon(unread, onMail)
            Spacer(Modifier.width(8.dp))
            CountPill(stations.size, onStations)
        }

        // ---- status line ----
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(11.dp).clip(CircleShape)
                .background(if (connected) StatusOk else Danger))
            Spacer(Modifier.width(7.dp))
            Text(
                if (connected) selfCall.ifEmpty { "connected" } else status.ifEmpty { "Not connected." },
                color = if (connected) Color.White else Muted, fontSize = 13.sp,
            )
        }

        if (busy.isBusy) {
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().background(Color(0xFF4A3200), RoundedCornerShape(4.dp)).padding(8.dp)) {
                Text(
                    "Frequency ${busy.state}" +
                        if (busy.waiting > 0) " — ${busy.waiting} line(s) waiting" else "",
                    color = Accent, fontSize = 13.sp,
                )
            }
        }

        if (connected) {
            Spacer(Modifier.height(10.dp))
            ChannelStrip(vm)
            Traffic(vm, canTx, Modifier.weight(1f).padding(top = 8.dp))
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Tap ☰ to connect to your station.", color = Muted, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun ChannelStrip(vm: MeshViewModel) {
    val lines by vm.client.lines.collectAsState()
    val display by vm.client.display.collectAsState()
    val selected by vm.client.selected.collectAsState()
    val keys = orderedKeys(display, lines)
    val current = selected?.takeIf { it in keys } ?: (keys.firstOrNull { it == "CQ" } ?: keys.firstOrNull())

    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        keys.forEach { k ->
            val isCur = k == current
            Box(
                Modifier.padding(end = 6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (isCur) Accent else Surface)
                    .border(1.dp, if (isCur) Accent else Color(0xFF444444), RoundedCornerShape(6.dp))
                    .clickable { vm.client.selectChannel(k) }
                    .padding(horizontal = 11.dp, vertical = 7.dp),
            ) {
                Text(display[k] ?: k, color = if (isCur) Bg else TextMain,
                    fontWeight = if (isCur) FontWeight.Bold else FontWeight.Normal, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun Traffic(vm: MeshViewModel, canTx: Boolean, modifier: Modifier) {
    val lines by vm.client.lines.collectAsState()
    val display by vm.client.display.collectAsState()
    val selected by vm.client.selected.collectAsState()
    val keys = orderedKeys(display, lines)
    val current = selected?.takeIf { it in keys } ?: (keys.firstOrNull { it == "CQ" } ?: keys.firstOrNull())
    val msgs = current?.let { lines[it] } ?: emptyList()

    Column(modifier.fillMaxWidth()) {
        val listState = rememberLazyListState()
        LaunchedEffect(msgs.size, current) {
            if (msgs.isNotEmpty()) listState.animateScrollToItem(msgs.size - 1)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f)
                .background(Panel, RoundedCornerShape(4.dp))
                .border(1.dp, Color(0xFF333333), RoundedCornerShape(4.dp))
                .padding(8.dp),
        ) {
            items(msgs) { MessageRow(it) }
        }
        if (canTx && current != null) {
            SendBar(current) { vm.send(current, it) }
        } else if (current != null) {
            Text("Watch-only — this station has remote transmit off.",
                color = Muted, fontSize = 12.sp, fontStyle = FontStyle.Italic,
                modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun MessageRow(m: ChatLine) {
    if (m.system) {
        Text(m.text, color = Muted, fontSize = 13.sp, fontStyle = FontStyle.Italic,
            modifier = Modifier.padding(vertical = 2.dp))
        return
    }
    Column(Modifier.padding(vertical = 3.dp)) {
        Row {
            Text("${m.who} ", color = if (m.mine) Accent else CallCyan,
                fontWeight = FontWeight.Bold, fontSize = 14.sp)
            if (m.meta.isNotEmpty()) Text(m.meta, color = Muted, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.Bottom).padding(bottom = 1.dp))
        }
        Text(m.text, color = TextMain, fontSize = 14.sp)
    }
}

@Composable
private fun SendBar(to: String, onSend: (String) -> Unit) {
    var draft by remember(to) { mutableStateOf("") }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = draft, onValueChange = { draft = it },
            placeholder = { Text("Message to $to") }, singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = { if (draft.isNotBlank()) { onSend(draft.trim()); draft = "" } },
            enabled = draft.isNotBlank(),
        ) { Text("➤", fontSize = 16.sp) }
    }
}

// ----------------------------------------------------------------- top-bar icons

@Composable
private fun BurgerIcon(onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp, 36.dp).clip(RoundedCornerShape(6.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(3) {
                Box(Modifier.size(22.dp, 2.5.dp).clip(RoundedCornerShape(1.5.dp)).background(Accent))
            }
        }
    }
}

@Composable
private fun BeaconIcon(onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp, 36.dp).clip(RoundedCornerShape(6.dp))
            .border(1.dp, Accent, RoundedCornerShape(6.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        // A broadcasting beacon: a solid source dot with two radiating rings.
        Canvas(Modifier.size(22.dp)) {
            val sw = 1.8.dp.toPx()
            drawCircle(Accent, radius = 2.6.dp.toPx())
            drawCircle(Accent, radius = 6.5.dp.toPx(), style = Stroke(width = sw))
            drawCircle(Accent, radius = 10.dp.toPx(), style = Stroke(width = sw))
        }
    }
}

@Composable
private fun EnvelopeIcon(unread: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp, 36.dp).clip(RoundedCornerShape(6.dp))
            .border(1.dp, Accent, RoundedCornerShape(6.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        // Envelope drawn (always renders, fills the button) — same as the station app.
        Canvas(Modifier.size(26.dp, 17.dp)) {
            val w = size.width; val h = size.height
            val sw = 1.8.dp.toPx()
            drawRoundRect(
                color = Accent, style = Stroke(width = sw),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
            drawPath(
                Path().apply {
                    moveTo(0f, 0f)
                    lineTo(w / 2f, h * 0.6f)
                    lineTo(w, 0f)
                },
                color = Accent, style = Stroke(width = sw),
            )
        }
        if (unread > 0) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(1.dp).size(16.dp)
                    .clip(CircleShape).background(Accent),
                contentAlignment = Alignment.Center,
            ) { Text("$unread", color = Bg, fontWeight = FontWeight.Bold, fontSize = 10.sp) }
        }
    }
}

@Composable
private fun CountPill(count: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp, 32.dp).clip(CircleShape)
            .border(1.dp, Accent, CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text("$count", color = Accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

// Channel (chip) order like the station's tabs: grouped by KIND — CQ first, then
// rooms, then DMs last. A STABLE sort by group only, so within each group the
// station's own order is preserved (once the station sends channels in tab order;
// an older station sends them alphabetically, but DMs still end up last here).
private fun orderedKeys(display: Map<String, String>, lines: Map<String, List<ChatLine>>): List<String> {
    val keys = display.keys.toList().ifEmpty { lines.keys.toList() }
    fun group(k: String): Int = when {
        k.equals("CQ", ignoreCase = true) -> 0
        isDmKey(k) -> 2
        else -> 1
    }
    return keys.sortedBy { group(it) }   // stable: keeps the station's within-group order
}

// A DM channel is keyed by a callsign (contains a digit, only call characters);
// rooms are plain words (CQ, WX, Emergency) with no digit.
private fun isDmKey(k: String): Boolean =
    !k.equals("CQ", ignoreCase = true) &&
        k.any { it.isDigit() } &&
        k.all { it.isLetterOrDigit() || it == '-' || it == '/' }

private fun ageText(heardMs: Long): String {
    if (heardMs <= 0L) return ""
    val secs = (System.currentTimeMillis() - heardMs) / 1000
    return when {
        secs < 60 -> "now"
        secs < 3600 -> "${secs / 60}m"
        else -> "${secs / 3600}h"
    }
}
