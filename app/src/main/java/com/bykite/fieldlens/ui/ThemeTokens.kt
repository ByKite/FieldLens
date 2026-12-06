package com.bykite.fieldlens.ui

import androidx.compose.ui.graphics.Color

/**
 * FieldLens Spatial Instrument Design Tokens
 * 90/9/1 discipline: Deep translucent slate surfaces, crisp 1dp hairlines,
 * restrained RF thermal telemetry accents (Electric Cyan, Amber Gold, Emerald, Coral).
 */
object FieldColors {
    val CanvasBg = Color(0xEC0B1220)          // Deep observatory glass
    val CardSurface = Color(0xDC131D31)       // Elevated slate surface
    val CardSurfaceActive = Color(0xEE1A2B48) // Active selected card
    val CardSubtle = Color(0xCC101828)        // Recessed chart/code well
    val BorderHairline = Color(0x3394A3B8)    // Subtle 1dp structural divider
    val BorderActive = Color(0xCC38BDF8)      // Active cyan outline

    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)

    // RF Telemetry Accents (<= 1% visual area for high-signal focus)
    val CyanPrimary = Color(0xFF38BDF8)       // E-plane / primary controls
    val AmberAccent = Color(0xFFF59E0B)       // H-plane / steering highlight
    val MagentaPeak = Color(0xFFEC4899)       // Peak radiation / hot thermal
    val EmeraldOk = Color(0xFF10B981)         // Healthy RF / challenge passed
    val CoralAlert = Color(0xFFF43F5E)        // Grating lobe / VSWR alert

    val ChipIdleBg = Color(0x991E293B)
    val ChipSelectedBg = Color(0x4038BDF8)
}
