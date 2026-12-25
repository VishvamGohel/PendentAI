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
 * Golden Soft layered aura canvas.
 * Sunlit ivory top → warm parchment base + subtle amber, terracotta & sage radial glows.
 * Pure static Canvas draw — zero blur/GPU overhead.
 */
@Composable
fun WarmAuraBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Alabaster.CanvasTop,
                    0.50f to Alabaster.CanvasMid,
                    1.0f to Alabaster.CanvasBottom,
                ),
            ),
        )
        // Sunlit top horizon glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Alabaster.AuraGoldenTop, Color.Transparent),
                center = Offset(size.width * 0.50f, size.height * -0.02f),
                radius = size.width * 1.05f,
            ),
            radius = size.width * 1.05f,
            center = Offset(size.width * 0.50f, size.height * -0.02f),
        )
        // Soft left-mid terracotta warmth
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Alabaster.AuraTerracotta, Color.Transparent),
                center = Offset(size.width * 0.10f, size.height * 0.62f),
                radius = size.width * 0.85f,
            ),
            radius = size.width * 0.85f,
            center = Offset(size.width * 0.10f, size.height * 0.62f),
        )
        // Quiet bottom-right ambient sage balance
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Alabaster.AuraSage, Color.Transparent),
                center = Offset(size.width * 0.92f, size.height * 0.84f),
                radius = size.width * 0.82f,
            ),
            radius = size.width * 0.82f,
            center = Offset(size.width * 0.92f, size.height * 0.84f),
        )
    }
}
