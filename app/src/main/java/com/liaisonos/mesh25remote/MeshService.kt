package com.liaisonos.mesh25remote

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

// Foreground service that keeps the app process alive while connected, so the
// WebSocket to the station stays up in the background (pressing Home no longer
// drops it) and notifications can still fire. This is the remote-head equivalent
// of the Mesh25 station app's "Allow background".
class MeshService : Service() {
    companion object {
        private const val CHAN = "mesh25remote.link"
        private const val ID = 42

        fun start(ctx: Context) =
            ContextCompat.startForegroundService(ctx, Intent(ctx, MeshService::class.java))

        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, MeshService::class.java))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        goForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()                 // refresh the text as the connection changes
        // Not sticky: if the OS kills us under pressure the process is gone and the
        // socket with it, so there's nothing to restore — don't relaunch a
        // disconnected zombie. The foreground state is what prevents that kill.
        return START_NOT_STICKY
    }

    private fun goForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID, build())
        }
    }

    private fun build(): android.app.Notification {
        val call = App.instance.client.station.value
        val text = when (App.instance.client.state.value) {
            ConnState.Connected -> if (call.isNotEmpty()) "Connected to $call" else "Connected"
            ConnState.Connecting -> "Connecting…"
            else -> "Reconnecting…"
        }
        val tap = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHAN)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Mesh25 Remote")
            .setContentText(text)
            .setContentIntent(tap)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHAN, "Background link", NotificationManager.IMPORTANCE_LOW)
            ch.description = "Keeps your station connected while the app is in the background."
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
    }
}
