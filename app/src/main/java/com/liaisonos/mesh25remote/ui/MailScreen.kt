package com.liaisonos.mesh25remote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.liaisonos.mesh25remote.Mail
import com.liaisonos.mesh25remote.MeshViewModel
import com.liaisonos.mesh25remote.ParkMail
import com.liaisonos.mesh25remote.SentMail

// Full-screen mail overlay (opened from the envelope), same role as the station
// app's Mail view. Inbox / Sent / Park, a reader, and a compose panel.
@Composable
fun MailScreen(vm: MeshViewModel, prefillTo: String, onClose: () -> Unit) {
    val inbox by vm.client.mail.collectAsState()
    val sent by vm.client.sent.collectAsState()
    val park by vm.client.park.collectAsState()
    val canTx by vm.client.canTx.collectAsState()

    var folder by remember { mutableStateOf(0) }            // 0 inbox, 1 sent, 2 park
    var reader by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var composing by remember { mutableStateOf(prefillTo.isNotEmpty()) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("‹ Back", color = Accent, fontSize = 15.sp) }
            Spacer(Modifier.width(4.dp))
            Text("Mail", color = Accent, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.weight(1f))
            if (canTx && !composing && reader == null)
                Button(onClick = { composing = true }) { Text("New", fontSize = 13.sp) }
        }
        Spacer(Modifier.heightIn(min = 8.dp))

        if (composing) {
            ComposePanel(
                prefillTo = prefillTo,
                onCancel = { composing = false },
                onSend = { to, subj, body, mesh -> vm.sendMail(to, subj, body, mesh); composing = false; folder = 1 },
            )
            return@Column
        }
        val r = reader
        if (r != null) {
            ReaderPanel(r.first, r.second, r.third) { reader = null }
            return@Column
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val unread = inbox.count { !it.read }
            FolderChip(if (unread > 0) "Inbox ($unread)" else "Inbox", folder == 0) { folder = 0 }
            Spacer(Modifier.width(6.dp))
            FolderChip("Sent", folder == 1) { folder = 1 }
            Spacer(Modifier.width(6.dp))
            FolderChip(if (park.isNotEmpty()) "Park (${park.size})" else "Park", folder == 2) { folder = 2 }
        }
        Spacer(Modifier.heightIn(min = 6.dp))

        when (folder) {
            0 -> if (inbox.isEmpty()) EmptyNote("No mail.")
                 else LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                     items(inbox) { m ->
                         MailRow(m) {
                             vm.markRead(m)
                             reader = Triple(
                                 m.subject.ifEmpty { "(no subject)" },
                                 "from ${m.from}${viaStr(m.via)} · ${stamp(m.ts)}", m.body)
                         }
                     }
                 }
            1 -> if (sent.isEmpty()) EmptyNote("Nothing sent.")
                 else LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                     items(sent) { s ->
                         SentRow(s) {
                             reader = Triple(
                                 s.subject.ifEmpty { "(no subject)" },
                                 "to ${s.to} · ${sentStatus(s)} · ${stamp(s.ts)}", s.body)
                         }
                     }
                 }
            else -> if (park.isEmpty()) EmptyNote("Not holding mail for anyone.")
                 else LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                     items(park) { p ->
                         ParkRow(p) {
                             reader = Triple(
                                 p.subject.ifEmpty { "(no subject)" },
                                 "${p.from} → ${p.to} · ${stamp(p.ts)}", p.body)
                         }
                     }
                 }
        }
    }
}

@Composable
private fun FolderChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick,
        label = { Text(label, fontSize = 12.sp) },
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Accent, selectedLabelColor = Bg),
    )
}

@Composable
private fun EmptyNote(text: String) {
    Text(text, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
}

@Composable
private fun ReaderPanel(subject: String, meta: String, body: String, onBack: () -> Unit) {
    TextButton(onClick = onBack) { Text("‹ Back", color = Accent, fontSize = 14.sp) }
    Text(subject, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    Text(meta, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
    Column(
        Modifier.fillMaxSize().background(Panel, RoundedCornerShape(4.dp)).padding(10.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(body, color = TextMain, fontSize = 14.sp)
    }
}

@Composable
private fun ComposePanel(
    prefillTo: String,
    onCancel: () -> Unit,
    onSend: (String, String, String, Boolean) -> Unit,
) {
    var to by remember { mutableStateOf(prefillTo) }
    var subject by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var mesh by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("New mail", color = Accent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("✕", color = Muted, fontSize = 18.sp) }
            Button(
                onClick = { onSend(to.trim(), subject.trim(), body.trim(), mesh) },
                enabled = to.isNotBlank() && (subject.isNotBlank() || body.isNotBlank()),
            ) { Text("➤", fontSize = 16.sp) }
        }
        OutlinedTextField(
            value = to, onValueChange = { to = it.uppercase() },
            label = { Text("To (callsign)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        OutlinedTextField(
            value = subject, onValueChange = { if (it.length <= 60) subject = it },
            label = { Text("Subject") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        OutlinedTextField(
            value = body, onValueChange = { if (it.length <= 500) body = it },
            label = { Text("Message (${body.length}/500)") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp).padding(top = 6.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = mesh, onCheckedChange = { mesh = it })
            Text("Route via mesh (up to 2 hops)", color = TextMain, fontSize = 13.sp)
        }
    }
}

@Composable
private fun MailRow(m: Mail, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.padding(end = 8.dp).size(8.dp)
                .background(if (m.read) Color.Transparent else Accent, RoundedCornerShape(4.dp))
        )
        Column(Modifier.weight(1f)) {
            Text(m.from, color = CallCyan,
                fontWeight = if (m.read) FontWeight.Normal else FontWeight.Bold, fontSize = 14.sp)
            Text(m.subject.ifEmpty { "(no subject)" },
                color = if (m.read) Muted else TextMain, fontSize = 13.sp, maxLines = 1)
        }
        Text(stamp(m.ts), color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun SentRow(s: SentMail, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("to ${s.to}", color = StatusOk, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(s.subject.ifEmpty { "(no subject)" }, color = TextMain, fontSize = 13.sp, maxLines = 1)
        }
        Text(sentStatus(s), color = if (s.acked) StatusOk else Accent, fontSize = 11.sp)
    }
}

@Composable
private fun ParkRow(p: ParkMail, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${p.from} → ${p.to}", color = CallCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(p.subject.ifEmpty { "(no subject)" }, color = TextMain, fontSize = 13.sp, maxLines = 1)
        }
        Text(stamp(p.ts), color = Muted, fontSize = 11.sp)
    }
}

private fun viaStr(via: String) = if (via.isNotEmpty()) " · via $via" else ""

private fun sentStatus(s: SentMail): String = when {
    s.acked && s.parkHost.isNotEmpty() -> "✓ picked up"
    s.acked -> "✓ delivered"
    s.parkHost.isNotEmpty() -> "⏳ awaiting pickup"
    s.attempts > 1 -> "⏳ pending (${s.attempts}×)"
    else -> "⏳ pending"
}

private fun stamp(ts: Long): String {
    if (ts <= 0L) return ""
    return SimpleDateFormat("MMM d HH:mm", Locale.getDefault()).format(Date(ts))
}
