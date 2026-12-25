package com.pendentai.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.pendentai.theme.Alabaster

/**
 * Lightweight static radial aura behind the Warm Alabaster canvas.
 * Gives selective glassmorphism (taskbar & orb) rich depth with virtually zero CPU/GPU cost.
 */
@Composable
fun WarmAuraBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = Alabaster.Background)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Alabaster.AuraTerracotta, Color.Transparent),
                center = Offset(size.width * 0.18f, size.height * 0.22f),
                radius = size.width * 0.72f,
            ),
            radius = size.width * 0.72f,
            center = Offset(size.width * 0.18f, size.height * 0.22f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Alabaster.AuraSage, Color.Transparent),
                center = Offset(size.width * 0.88f, size.height * 0.42f),
                radius = size.width * 0.68f,
            ),
            radius = size.width * 0.68f,
            center = Offset(size.width * 0.88f, size.height * 0.42f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Alabaster.AuraAmber, Color.Transparent),
                center = Offset(size.width * 0.48f, size.height * 0.88f),
                radius = size.width * 0.76f,
            ),
            radius = size.width * 0.76f,
            center = Offset(size.width * 0.48f, size.height * 0.88f),
        )
    }
}
