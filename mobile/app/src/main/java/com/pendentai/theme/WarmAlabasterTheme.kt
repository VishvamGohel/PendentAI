package com.pendentai.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.pendentai.R

/**
 * Claude-style Editorial Pairing (open-source):
 * - EditorialSerif (Newsreader): headings, brand title, greeting, card titles
 * - CleanSans (Inter): buttons, labels, metadata, lists (closest open-source twin to iOS SF Pro)
 */
val EditorialSerif = FontFamily(
    Font(R.font.newsreader_regular, FontWeight.Normal),
    Font(R.font.newsreader_semibold, FontWeight.SemiBold),
    Font(R.font.newsreader_semibold, FontWeight.Bold),
)

val CleanSans = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_semibold, FontWeight.Bold),
)

/** Locked Palette — 02 · Warm Alabaster + Selective Warm Glassmorphism tokens. */
object Alabaster {
    val Background = Color(0xFFF5F1E9)
    val Surface = Color(0xFFFFFEFB)
    val SurfaceVariant = Color(0xFFEFECE4)
    val Border = Color(0xFFE3DFD6)
    val InkPrimary = Color(0xFF181715)
    val InkSecondary = Color(0xFF5D5850)
    val InkMuted = Color(0xFF777269)
    val InkSubtle = Color(0xFF8A847A)
    val Terracotta = Color(0xFFC86D3B)
    val Sage = Color(0xFF3F7D58)
    val AmbientSage = Color(0xFF4F8470)
    val Danger = Color(0xFFB84233)

    // Selective glass & Golden Soft depth tokens (CPU-safe gradients + warm shadows)
    val CanvasTop = Color(0xFFFAF3E6)
    val CanvasMid = Color(0xFFF3EBDC)
    val CanvasBottom = Color(0xFFE7DAC4)
    val WarmShadow = Color(0xFF2E2418)

    val CardTop = Color(0xEBFFFFFC)
    val CardBottom = Color(0xD6FBF8F2)
    val PillTop = Color(0xF2FFFFFD)
    val PillBottom = Color(0xE0F8F4EC)
    val DarkTop = Color(0xFF2C2925)
    val DarkBottom = Color(0xFF151412)

    val NavGlass = Color(0xDCFFFEFB) // soft warm translucent ivory
    val NavGlassBottom = Color(0xCCF7F2E9)
    val SpecularEdgeTop = Color(0xF2FFFFFF) // crisp top light-catch rim
    val SpecularEdgeBottom = Color(0x88DDD4C3)

    // Golden Soft radial aura glows (intensity 0.72)
    val AuraGoldenTop = Color(0x3BE2A25C)   // ~23% sunlit amber
    val AuraTerracotta = Color(0x29C86D3B)  // ~16% soft terracotta
    val AuraSage = Color(0x1F4F8470)        // ~12% quiet ambient sage
    val AuraAmber = Color(0x24D9A45B)
}

private val WarmAlabasterColors = lightColorScheme(
    primary = Alabaster.InkPrimary,
    onPrimary = Alabaster.Surface,
    secondary = Alabaster.Terracotta,
    onSecondary = Color(0xFFFFFDF9),
    tertiary = Alabaster.Sage,
    background = Alabaster.Background,
    onBackground = Alabaster.InkPrimary,
    surface = Alabaster.Surface,
    onSurface = Alabaster.InkPrimary,
    surfaceVariant = Alabaster.SurfaceVariant,
    onSurfaceVariant = Alabaster.InkSecondary,
    outline = Alabaster.Border,
    error = Alabaster.Danger,
    onError = Color.White,
)

private val WarmAlabasterTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = EditorialSerif,
        fontSize = 27.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp,
        color = Alabaster.InkPrimary,
    ),
    titleMedium = TextStyle(
        fontFamily = EditorialSerif,
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
        color = Alabaster.InkPrimary,
    ),
    bodyMedium = TextStyle(
        fontFamily = CleanSans,
        fontSize = 15.sp,
        fontWeight = FontWeight.Normal,
        color = Alabaster.InkPrimary,
    ),
    bodySmall = TextStyle(
        fontFamily = CleanSans,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.Normal,
        color = Alabaster.InkMuted,
    ),
    labelMedium = TextStyle(
        fontFamily = CleanSans,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = Alabaster.InkSecondary,
    ),
)

@Composable
fun WarmAlabasterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WarmAlabasterColors,
        typography = WarmAlabasterTypography,
        content = content,
    )
}
