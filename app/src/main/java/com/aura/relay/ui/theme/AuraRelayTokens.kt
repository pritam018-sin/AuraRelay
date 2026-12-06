package com.aura.relay.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Single source of truth for AuraRelay visual branding.
 * Aligned with the Aura Suite Obsidian-Glass design language.
 */
object AuraRelayTokens {
    // 60% Canvas & Surfaces
    val BgObsidian = Color(0xFF07090E)
    val SurfaceCard = Color(0xFF10141E)
    val SurfaceElevated = Color(0xFF161C2A)
    val SurfaceGlass = Color(0x18FFFFFF)

    // Borders & Hairlines
    val BorderSubtle = Color(0xFF1E2638)
    val BorderGlass = Color(0x24FFFFFF)

    // Typography Hierarchy
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)

    // Semantic Brand Accents (10%)
    val AccentCyan = Color(0xFF00E5FF)
    val AccentSky = Color(0xFF0EA5E9)
    val AccentEmerald = Color(0xFF10B981)
    val AccentAmber = Color(0xFFF59E0B)
    val AccentRose = Color(0xFFF43F5E)
    val AccentViolet = Color(0xFF8B5CF6)

    // Gradients
    val CyanGradient = Brush.linearGradient(
        colors = listOf(AccentCyan, AccentSky)
    )
    val EmeraldGradient = Brush.linearGradient(
        colors = listOf(AccentEmerald, Color(0xFF059669))
    )
    val VioletGradient = Brush.linearGradient(
        colors = listOf(AccentViolet, Color(0xFF6D28D9))
    )
    val CardGradient = Brush.linearGradient(
        colors = listOf(Color(0xFF131926), Color(0xFF0D121C))
    )
}
