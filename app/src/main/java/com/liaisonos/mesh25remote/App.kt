package com.liaisonos.mesh25remote

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

// Process-scoped home for the connection. The WebSocket client lives HERE (not in
// the Activity's ViewModel) so it keeps running while the app is backgrounded and
// a foreground service (MeshService) holds the process alive. Notifications are
// posted from here too, so they fire whether or not an Activity exists.
class App : Application() {
    companion object {
        lateinit var instance: App
            private set
    }

    val prefs by lazy { Prefs(this) }
    val notifier by lazy { Notifier(this) }
    val client = MeshClient()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var bg = false        // background anchor wanted?
    @Volatile private var startedActivities = 0   // >0 means the app is in the foreground

    // Single source of truth for the notify toggles (the UI observes these).
    val notifyDm = MutableStateFlow(true)
    val notifyRoom = MutableStateFlow(true)
    val notifyMail = MutableStateFlow(true)
    val notifyBeacon = MutableStateFlow(false)

    override fun onCreate() {
        super.onCreate()
        instance = this
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { startedActivities++ }
            override fun onActivityStopped(a: Activity) { startedActivities-- }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        notifyDm.value = prefs.notifyDm
        notifyRoom.value = prefs.notifyRoom
        notifyMail.value = prefs.notifyMail
        notifyBeacon.value = prefs.notifyBeacon

        // Events -> notifications, app-scoped (survive Activity teardown).
        scope.launch {
            client.events.collect { ev -> postEvent(ev) }
        }
        // Keep the ongoing notification's text current; a refuse won't recover on
        // its own, so drop the background anchor for it.
        scope.launch {
            client.state.collect { st ->
                if (st == ConnState.Refused) stopBackground()
                else if (bg) MeshService.start(this@App)   // refresh "Connected to …"
            }
        }
    }

    fun setNotifyDm(v: Boolean) { prefs.notifyDm = v; notifyDm.value = v }
    fun setNotifyRoom(v: Boolean) { prefs.notifyRoom = v; notifyRoom.value = v }
    fun setNotifyMail(v: Boolean) { prefs.notifyMail = v; notifyMail.value = v }
    fun setNotifyBeacon(v: Boolean) { prefs.notifyBeacon = v; notifyBeacon.value = v }

    fun testNotification() =
        notifier.show("Mesh25 Remote", "Test notification — alerts are working.")

    // Keep the process alive in the background (and stop it on operator disconnect).
    fun startBackground() { bg = true; MeshService.start(this) }
    fun stopBackground() { bg = false; MeshService.stop(this) }

    private fun postEvent(ev: MeshEvent) {
        when (ev) {
            is MeshEvent.Line -> {
                // Skip if the operator is foreground and already looking at this channel.
                val viewing = startedActivities > 0 &&
                    client.selected.value?.equals(ev.channel, ignoreCase = true) == true
                if (!viewing) {
                    if (ev.dm) {
                        if (notifyDm.value) notifier.show("DM from ${ev.who}", ev.text)
                    } else if (notifyRoom.value) {
                        val room = client.display.value[ev.channel] ?: ev.channel
                        notifier.show("${ev.who} · $room", ev.text)
                    }
                }
            }
            is MeshEvent.NewMail ->
                if (notifyMail.value)
                    notifier.show("Mail from ${ev.from}", ev.subject.ifEmpty { "(no subject)" })
            is MeshEvent.Heard ->
                if (notifyBeacon.value) notifier.show("Station heard", ev.call)
        }
    }
}
