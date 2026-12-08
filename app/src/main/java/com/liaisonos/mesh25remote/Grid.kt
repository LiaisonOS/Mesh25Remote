package com.liaisonos.mesh25remote

// Maidenhead locator -> centre latitude/longitude. Returns null if the grid is
// not a usable 4- or 6-character square. Used to plot roster stations on the
// map (the remote head only receives grids, not raw coordinates).
fun gridToLatLon(gridRaw: String): Pair<Double, Double>? {
    val g = gridRaw.trim().uppercase()
    if (g.length < 4) return null
    val f0 = g[0] - 'A'; val f1 = g[1] - 'A'
    if (f0 !in 0..17 || f1 !in 0..17) return null
    if (!g[2].isDigit() || !g[3].isDigit()) return null

    var lon = f0 * 20.0 - 180.0 + (g[2] - '0') * 2.0
    var lat = f1 * 10.0 - 90.0 + (g[3] - '0') * 1.0

    if (g.length >= 6 && g[4] in 'A'..'X' && g[5] in 'A'..'X') {
        lon += (g[4] - 'A') * (2.0 / 24.0) + (2.0 / 24.0) / 2.0   // + centre of subsquare
        lat += (g[5] - 'A') * (1.0 / 24.0) + (1.0 / 24.0) / 2.0
    } else {
        lon += 1.0   // centre of the 2deg-wide square
        lat += 0.5   // centre of the 1deg-tall square
    }
    return lat to lon
}
