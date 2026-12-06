package com.aura.relay.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val AuraRelayDarkColorScheme = darkColorScheme(
    primary = AuraRelayTokens.AccentCyan,
    onPrimary = AuraRelayTokens.BgObsidian,
    secondary = AuraRelayTokens.AccentViolet,
    onSecondary = AuraRelayTokens.TextPrimary,
    tertiary = AuraRelayTokens.AccentEmerald,
    onTertiary = AuraRelayTokens.BgObsidian,
    background = AuraRelayTokens.BgObsidian,
    onBackground = AuraRelayTokens.TextPrimary,
    surface = AuraRelayTokens.SurfaceCard,
    onSurface = AuraRelayTokens.TextPrimary,
    surfaceVariant = AuraRelayTokens.SurfaceElevated,
    onSurfaceVariant = AuraRelayTokens.TextSecondary,
    outline = AuraRelayTokens.BorderSubtle,
    error = AuraRelayTokens.AccentRose,
    onError = AuraRelayTokens.TextPrimary
)

val AuraRelayTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        letterSpacing = (-0.4).sp,
        color = AuraRelayTokens.TextPrimary
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        letterSpacing = (-0.2).sp,
        color = AuraRelayTokens.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        color = AuraRelayTokens.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = AuraRelayTokens.TextSecondary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        letterSpacing = 0.3.sp,
        color = AuraRelayTokens.TextSecondary
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 34.sp,
        letterSpacing = 4.sp,
        fontFeatureSettings = "tnum",
        color = AuraRelayTokens.TextPrimary
    )
)

@Composable
fun AuraRelayTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AuraRelayDarkColorScheme,
        typography = AuraRelayTypography,
        content = content
    )
}
