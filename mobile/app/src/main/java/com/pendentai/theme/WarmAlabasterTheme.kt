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

    // Selective glass tokens (applied only to floating taskbar & pearl orb)
    val NavGlass = Color(0xCCFFFEFB) // crisp ~80% translucent ivory
    val SpecularEdgeTop = Color(0xEAFFFFFF) // bright top light-catch rim
    val SpecularEdgeBottom = Color(0x88DDD7CB)
    val AuraTerracotta = Color(0x28C86D3B)
    val AuraSage = Color(0x244F8470)
    val AuraAmber = Color(0x22D9A45B)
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
