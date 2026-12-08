package com.liaisonos.mesh25remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

// OSM tile fetcher for the map: memory cache -> disk cache -> network, mirroring
// the station app's "cache-first, online fallback" behaviour. Tiles fetched once
// stay on disk, so a seeded area still draws with no internet; and the pins plot
// from grids regardless, so the map is useful even when no tile loads.
object TileStore {
    private val mem = object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private fun key(z: Int, x: Int, y: Int) = "$z/$x/$y"

    suspend fun get(ctx: Context, z: Int, x: Int, y: Int): Bitmap? {
        val k = key(z, x, y)
        mem.get(k)?.let { return it }
        return withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "tiles/$z/$x").apply { mkdirs() }
            val f = File(dir, "$y.png")
            if (f.exists()) {
                BitmapFactory.decodeFile(f.absolutePath)?.also { mem.put(k, it) }
            } else {
                runCatching {
                    val req = Request.Builder()
                        .url("https://tile.openstreetmap.org/$z/$x/$y.png")
                        .header("User-Agent", "Mesh25Remote/0.1")   // generic client, no PII
                        .build()
                    http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val bytes = resp.body?.bytes() ?: return@use null
                        f.writeBytes(bytes)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { mem.put(k, it) }
                    }
                }.getOrNull()
            }
        }
    }
}
