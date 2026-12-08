package com.liaisonos.mesh25remote

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

// Posts Android notifications for mesh traffic (DMs, room chat, mail, stations
// heard), same idea as the Mesh25 station app. Honouring the per-type toggles is
// the caller's job; this just builds and shows one.
class Notifier(private val ctx: Context) {
    companion object {
        private const val CHAN = "mesh25remote.traffic"
        private var nextId = 1
    }

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHAN, "Mesh traffic", NotificationManager.IMPORTANCE_HIGH)
            ch.description = "Messages, mail and stations from your Mesh25 station."
            ctx.getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
    }

    fun show(title: String, text: String) {
        val n = NotificationCompat.Builder(ctx, CHAN)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        // POST_NOTIFICATIONS may be denied (Android 13+): fail quietly.
        try {
            NotificationManagerCompat.from(ctx).notify(nextId++, n)
        } catch (_: SecurityException) {
        }
    }
}
