package com.liaisonos.mesh25remote.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan
import com.liaisonos.mesh25remote.Station
import com.liaisonos.mesh25remote.TileStore
import com.liaisonos.mesh25remote.gridToLatLon

private data class MapPin(
    val call: String, val grid: String, val comment: String,
    val lat: Double, val lon: Double, val reported: Boolean,
)

private fun mercY(lat: Double): Double {
    val r = lat * Math.PI / 180.0
    return (1 - ln(tan(r) + 1 / cos(r)) / Math.PI) / 2
}

// Full-screen slippy map, same look and behaviour as the station app's
// qml/MapView.qml: OSM tiles, drag-to-pan, pinch/double-tap zoom, teardrop
// pins. Stations plot at their beacon grid; no "ME" pin (a head is not a
// station on air).
@Composable
fun MapOverlay(
    stations: List<Station>,
    selfGrid: String,
    selfLat: Double?,
    selfLon: Double?,
    canTx: Boolean,
    onDm: (String) -> Unit,
    onClose: () -> Unit,
) {
    val pins = remember(stations) {
        stations.mapNotNull { s ->
            // Prefer the position the station already sent us; fall back to its grid.
            val pos: Pair<Double, Double>? =
                if (s.lat != null && s.lon != null && !s.lat.isNaN() && !s.lon.isNaN())
                    s.lat to s.lon
                else gridToLatLon(s.grid)
            pos?.let { (la, lo) -> MapPin(s.call, s.grid, s.comment, la, lo, s.reported) }
        }
    }
    // "ME" = the station we're operating (its own position); grid as fallback.
    val mePos = remember(selfLat, selfLon, selfGrid) {
        if (selfLat != null && selfLon != null && !selfLat.isNaN() && !selfLon.isNaN())
            selfLat to selfLon
        else gridToLatLon(selfGrid)
    }
    val start = remember(mePos, pins) {
        mePos ?: pins.firstOrNull()?.let { it.lat to it.lon } ?: (45.5 to -73.6)
    }

    var centerLat by remember { mutableStateOf(start.first) }
    var centerLon by remember { mutableStateOf(start.second) }
    var zoom by remember { mutableStateOf(12.0) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var selected by remember { mutableStateOf<MapPin?>(null) }

    fun clampZoom(z: Double) = z.coerceIn(3.0, 19.0)
    fun projX(lon: Double): Float {
        val n = 2.0.pow(zoom) * 256
        return (((lon - centerLon) / 360.0) * n + size.width / 2.0).toFloat()
    }
    fun projY(lat: Double): Float {
        val n = 2.0.pow(zoom) * 256
        return ((mercY(lat) - mercY(centerLat)) * n + size.height / 2.0).toFloat()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFFAAD3DF))      // sea, under the tiles
            .onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    if (gestureZoom != 1f)
                        zoom = clampZoom(zoom + ln(gestureZoom.toDouble()) / ln(2.0))
                    val n = 2.0.pow(zoom) * 256
                    centerLon -= pan.x / n * 360.0
                    val cyPx = mercY(centerLat) * n - pan.y
                    val g = Math.PI * (1 - 2 * cyPx / n)
                    centerLat = atan(sinh(g)) * 180.0 / Math.PI
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { zoom = clampZoom(zoom + 1) },
                    onTap = { selected = null },
                )
            }
    ) {
        if (size != IntSize.Zero) {
            // ---- tile layer ----
            val tz = Math.round(zoom).toInt()
            val n = 2.0.pow(tz)
            val ni = n.toInt()
            val cx = (centerLon + 180.0) / 360.0 * n
            val cyw = mercY(centerLat) * n
            val tilePx = 256 * 2.0.pow(zoom - tz)
            val halfW = (size.width / 2.0) / tilePx + 1
            val halfH = (size.height / 2.0) / tilePx + 1
            val x0 = floor(cx - halfW).toInt(); val x1 = floor(cx + halfW).toInt()
            val y0 = floor(cyw - halfH).toInt(); val y1 = floor(cyw + halfH).toInt()
            for (ty in y0..y1) {
                if (ty < 0 || ty >= ni) continue
                for (tx in x0..x1) {
                    val wx = ((tx % ni) + ni) % ni
                    val sx = ((tx - cx) * tilePx + size.width / 2.0).roundToInt()
                    val sy = ((ty - cyw) * tilePx + size.height / 2.0).roundToInt()
                    TileImage(tz, wx, ty, tilePx.roundToInt(), sx, sy)
                }
            }

            // ---- station pins ----
            pins.forEach { p ->
                PinMarker(p.call, projX(p.lon), projY(p.lat)) { selected = p }
            }
            // ---- my own station (ME) ----
            mePos?.let { (la, lo) ->
                PinMarker("ME", projX(lo), projY(la), me = true) {}
            }
        }

        // ---- zoom + centre-on-me controls ----
        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RoundBtn("+") { zoom = clampZoom(zoom + 1) }
            RoundBtn("–") { zoom = clampZoom(zoom - 1) }   // en-dash minus
            mePos?.let { me ->
                RoundBtn("ME") { centerLat = me.first; centerLon = me.second }
            }
        }
        // ---- close ---- (below the system status bar / battery indicator)
        RoundBtn(
            "✕",
            Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.statusBars).padding(12.dp),
        ) { onClose() }

        // ---- attribution (required for OSM tiles), above the nav bar ----
        Box(Modifier.align(Alignment.BottomEnd).windowInsetsPadding(WindowInsets.navigationBars)) {
            Text(
                "© OpenStreetMap",
                color = Color(0xFF222222), fontSize = 10.sp,
                modifier = Modifier.background(Color(0x99FFFFFF)).padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }

        // ---- nothing to plot yet (so an empty map isn't a mystery) ----
        if (pins.isEmpty() && mePos == null) {
            Text(
                "No station positions to plot yet.",
                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp)
                    .clip(RoundedCornerShape(6.dp)).background(Color(0xCC14161A))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }

        // ---- selected-station card ----
        selected?.let { p ->
            androidx.compose.foundation.layout.Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp)
                    .clip(RoundedCornerShape(10.dp)).background(Color(0xF2EEF1F4))
                    .border(1.dp, DrawerLine, RoundedCornerShape(10.dp)).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(p.call, color = DrawerCall, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    val sub = buildString {
                        append(p.grid)
                        if (p.comment.isNotEmpty()) append("  ·  ${p.comment}")
                        if (p.reported) append("  ·  via the net")
                    }
                    Text(sub, color = DrawerSub, fontSize = 13.sp)
                }
                if (canTx) {
                    Box(
                        Modifier.size(70.dp, 40.dp).clip(RoundedCornerShape(6.dp)).background(Accent)
                            .pointerInput(p.call) { detectTapGestures { onDm(p.call) } },
                        contentAlignment = Alignment.Center,
                    ) { Text("DM", color = Bg, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                }
            }
        }
    }
}

@Composable
private fun TileImage(z: Int, x: Int, y: Int, px: Int, sx: Int, sy: Int) {
    val ctx = LocalContext.current
    var bmp by remember(z, x, y) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(z, x, y) { bmp = TileStore.get(ctx, z, x, y) }
    val dp = with(LocalDensity.current) { px.toDp() }
    Box(Modifier.offset { IntOffset(sx, sy) }.size(dp)) {
        bmp?.let {
            Image(
                it.asImageBitmap(), contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds,
            )
        }
    }
}

// Teardrop pin whose tip sits on the station coordinate. The 60x70 box places
// the tip at local (30, 62), so the container offset puts (tipX, tipY) on-screen.
@Composable
private fun PinMarker(label: String, xTip: Float, yTip: Float, me: Boolean = false, onTap: () -> Unit) {
    val d = LocalDensity.current
    // 70x74 box: head sits low, the label rides ABOVE it with a gap; the tip is
    // at local (35, 62), so the container offset puts (xTip, yTip) on the coord.
    val tipX = with(d) { 35.dp.toPx() }
    val tipY = with(d) { 62.dp.toPx() }
    val color = if (me) Accent else CallCyan
    Box(
        Modifier
            .offset { IntOffset((xTip - tipX).roundToInt(), (yTip - tipY).roundToInt()) }
            .size(70.dp, 74.dp)
            .pointerInput(label) { detectTapGestures { onTap() } }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val headCy = 38.dp.toPx()
            val headR = 11.dp.toPx()
            val tipPy = 62.dp.toPx()
            val tail = Path().apply {
                moveTo(cx - 6.dp.toPx(), headCy + 5.dp.toPx())
                lineTo(cx + 6.dp.toPx(), headCy + 5.dp.toPx())
                lineTo(cx, tipPy)
                close()
            }
            drawPath(tail, color)
            drawPath(tail, Color.White, style = Stroke(width = 2.dp.toPx()))
            drawCircle(color, headR, Offset(cx, headCy))
            drawCircle(Color.White, headR, Offset(cx, headCy), style = Stroke(width = 2.dp.toPx()))
            if (me) drawCircle(Color.White, 4.5.dp.toPx(), Offset(cx, headCy))   // ME centre dot
        }
        // Callsign chip above the head (smaller text, no overlap).
        Box(
            Modifier.align(Alignment.TopCenter)
                .clip(RoundedCornerShape(3.dp)).background(Color(0xCC14161A))
                .padding(horizontal = 4.dp, vertical = 1.dp)
        ) {
            Text(label, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun RoundBtn(glyph: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(46.dp).clip(CircleShape).background(Color(0xCC14161A))
            .border(1.dp, Accent, CircleShape)
            .pointerInput(glyph) { detectTapGestures { onClick() } },
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, color = Accent, fontWeight = FontWeight.Bold,
            fontSize = if (glyph.length > 1) 15.sp else 24.sp)
    }
}
