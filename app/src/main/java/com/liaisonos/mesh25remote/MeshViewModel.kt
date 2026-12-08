package com.liaisonos.mesh25remote

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// Thin Activity-scoped front for the process-scoped App singletons. The client
// and notifications live in App (not here), so the connection survives the
// Activity being backgrounded or recreated — the ViewModel no longer owns or
// tears down the socket.
class MeshViewModel(app: Application) : AndroidViewModel(app) {
    private val appI = app as App
    private val prefs = appI.prefs
    val client = appI.client

    var host: String = prefs.host
    var port: Int = prefs.port
    var token: String = prefs.token

    private val _profiles = MutableStateFlow(prefs.profiles)
    val profiles: StateFlow<List<Conn>> = _profiles.asStateFlow()

    val notifyDm: StateFlow<Boolean> = appI.notifyDm.asStateFlow()
    val notifyRoom: StateFlow<Boolean> = appI.notifyRoom.asStateFlow()
    val notifyMail: StateFlow<Boolean> = appI.notifyMail.asStateFlow()
    val notifyBeacon: StateFlow<Boolean> = appI.notifyBeacon.asStateFlow()

    fun connect(host: String, port: Int, token: String) {
        this.host = host; this.port = port; this.token = token
        prefs.host = host; prefs.port = port; prefs.token = token
        client.connect(host, port, token)
        appI.startBackground()          // keep the link alive in the background
    }

    fun disconnect() {
        client.disconnect()
        appI.stopBackground()
    }

    fun send(to: String, text: String) = client.send(to, text)

    fun beaconNow() = client.beaconNow()

    fun markRead(mail: Mail) = client.markRead(mail)

    fun sendMail(to: String, subject: String, body: String, mesh: Boolean) =
        client.sendMail(to, subject, body, mesh)

    // ---- notifications (delegate to the app singleton) ----

    fun setNotifyDm(v: Boolean) = appI.setNotifyDm(v)
    fun setNotifyRoom(v: Boolean) = appI.setNotifyRoom(v)
    fun setNotifyMail(v: Boolean) = appI.setNotifyMail(v)
    fun setNotifyBeacon(v: Boolean) = appI.setNotifyBeacon(v)

    fun testNotification() = appI.testNotification()

    // ---- saved connections ----

    fun saveProfile(name: String, host: String, port: Int, token: String) {
        if (name.isBlank() || host.isBlank()) return
        val list = (prefs.profiles.filterNot { it.name.equals(name, ignoreCase = true) } +
            Conn(name.trim(), host.trim(), port, token.trim()))
            .sortedBy { it.name.lowercase() }
        prefs.profiles = list
        _profiles.value = list
    }

    fun deleteProfile(name: String) {
        val list = prefs.profiles.filterNot { it.name.equals(name, ignoreCase = true) }
        prefs.profiles = list
        _profiles.value = list
    }

    // NOTE: deliberately NO onCleared disconnect — the connection is owned by App
    // and must outlive this Activity-scoped ViewModel.
}
