package com.liaisonos.mesh25remote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// The last station the operator connected to (so the app comes back ready),
// plus a list of saved connections they can pick from.
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("mesh25remote", Context.MODE_PRIVATE)

    var host: String
        get() = sp.getString("host", "") ?: ""
        set(v) = sp.edit().putString("host", v).apply()

    var port: Int
        get() = sp.getInt("port", 25250)
        set(v) = sp.edit().putInt("port", v).apply()

    var token: String
        get() = sp.getString("token", "") ?: ""
        set(v) = sp.edit().putString("token", v).apply()

    // Notification toggles (match the Mesh25 station app's set).
    var notifyDm: Boolean
        get() = sp.getBoolean("notifyDm", true)
        set(v) = sp.edit().putBoolean("notifyDm", v).apply()
    var notifyRoom: Boolean
        get() = sp.getBoolean("notifyRoom", true)
        set(v) = sp.edit().putBoolean("notifyRoom", v).apply()
    var notifyMail: Boolean
        get() = sp.getBoolean("notifyMail", true)
        set(v) = sp.edit().putBoolean("notifyMail", v).apply()
    var notifyBeacon: Boolean
        get() = sp.getBoolean("notifyBeacon", false)   // beacons are chatty; off by default
        set(v) = sp.edit().putBoolean("notifyBeacon", v).apply()

    // Saved connection profiles, stored as a JSON array under "profiles".
    var profiles: List<Conn>
        get() {
            val raw = sp.getString("profiles", "") ?: ""
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val name = o.optString("name")
                    if (name.isBlank()) return@mapNotNull null
                    Conn(name, o.optString("host"), o.optInt("port", 25250), o.optString("token"))
                }
            }.getOrDefault(emptyList())
        }
        set(v) {
            val arr = JSONArray()
            v.forEach { c ->
                arr.put(JSONObject()
                    .put("name", c.name).put("host", c.host)
                    .put("port", c.port).put("token", c.token))
            }
            sp.edit().putString("profiles", arr.toString()).apply()
        }
}
