package com.liaisonos.mesh25remote.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Palette mirrors the Mesh25 station app exactly (android/Mesh25/qml/Main.qml),
// so the remote head reads as the same product.
//
// Dark main view:
val Accent   = Color(0xFFA3E635)   // lime — interactive accent / highlight
val Muted    = Color(0xFF9AA0A8)
val StatusOk = Color(0xFF4ADE80)   // green — reserved for status (connected / fix)
val CallCyan = Color(0xFF5CC8E8)   // callsigns / identities — pairs with the lime
val TextMain = Color(0xFFE8E8E8)
val Bg       = Color(0xFF14161A)
val Surface  = Color(0xFF1E2228)
val Danger   = Color(0xFFEF4444)
val Panel    = Color(0xFF0F1114)   // traffic / reader background

// Light drawers (contrast against the dark main view):
val DrawerBg   = Color(0xFFEEF1F4)
val DrawerInk  = Color(0xFF1B1E23)   // primary text on light
val DrawerSub  = Color(0xFF5B636C)   // secondary text on light
val DrawerHead = Color(0xFF3F6212)   // deep lime — headings on light
val DrawerCall = Color(0xFF0E7490)   // callsign on light
val DrawerCard = Color(0xFFFFFFFF)   // list row / input surface
val DrawerLine = Color(0xFFD3D8DE)   // dividers / borders on light

private val scheme = darkColorScheme(
    primary = Accent,
    onPrimary = Bg,
    secondary = Accent,
    background = Bg,
    onBackground = TextMain,
    surface = Surface,
    onSurface = TextMain,
    surfaceVariant = Surface,
    onSurfaceVariant = Muted,
    outline = Color(0xFF555B63),
    error = Danger,
)

@Composable
fun Mesh25Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
