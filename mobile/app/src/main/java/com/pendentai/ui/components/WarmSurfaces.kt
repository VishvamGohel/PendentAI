package com.pendentai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pendentai.theme.Alabaster

/**
 * Shared Golden Soft elevation & surface primitives (warm umber shadows,
 * top-lit specular rims, subtle vertical ivory gradients — zero blur cost).
 */
fun Modifier.warmCardSurface(
    shape: Shape = RoundedCornerShape(20.dp),
    accentBorder: Boolean = false,
    elevation: Dp = 9.dp,
): Modifier = this
    .shadow(
        elevation = elevation,
        shape = shape,
        ambientColor = Alabaster.WarmShadow.copy(alpha = 0.09f),
        spotColor = Alabaster.WarmShadow.copy(alpha = 0.07f),
    )
    .clip(shape)
    .background(
        brush = Brush.verticalGradient(
            colors = listOf(Alabaster.CardTop, Alabaster.CardBottom),
        ),
    )
    .border(
        width = 1.dp,
        brush = Brush.verticalGradient(
            colors = if (accentBorder) {
                listOf(
                    Alabaster.Terracotta.copy(alpha = 0.42f),
                    Alabaster.Terracotta.copy(alpha = 0.24f),
                )
            } else {
                listOf(
                    Alabaster.SpecularEdgeTop,
                    Alabaster.SpecularEdgeBottom.copy(alpha = 0.45f),
                )
            },
        ),
        shape = shape,
    )

fun Modifier.warmPillSurface(
    shape: Shape = RoundedCornerShape(999.dp),
    elevation: Dp = 4.dp,
): Modifier = this
    .shadow(
        elevation = elevation,
        shape = shape,
        ambientColor = Alabaster.WarmShadow.copy(alpha = 0.09f),
        spotColor = Alabaster.WarmShadow.copy(alpha = 0.06f),
    )
    .clip(shape)
    .background(
        brush = Brush.verticalGradient(
            colors = listOf(Alabaster.PillTop, Alabaster.PillBottom),
        ),
    )
    .border(
        width = 1.dp,
        brush = Brush.verticalGradient(
            colors = listOf(Alabaster.SpecularEdgeTop, Alabaster.SpecularEdgeBottom.copy(alpha = 0.4f)),
        ),
        shape = shape,
    )

fun Modifier.warmDarkPillSurface(
    shape: Shape = RoundedCornerShape(999.dp),
    elevation: Dp = 6.dp,
): Modifier = this
    .shadow(
        elevation = elevation,
        shape = shape,
        ambientColor = Alabaster.WarmShadow.copy(alpha = 0.26f),
        spotColor = Alabaster.WarmShadow.copy(alpha = 0.20f),
    )
    .clip(shape)
    .background(
        brush = Brush.verticalGradient(
            colors = listOf(Alabaster.DarkTop, Alabaster.DarkBottom),
        ),
    )
    .border(
        width = 0.75.dp,
        brush = Brush.verticalGradient(
            colors = listOf(Color(0x2BFFFFFF), Color.Transparent),
        ),
        shape = shape,
    )

@Composable
fun WarmCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    accentBorder: Boolean = false,
    elevation: Dp = 9.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.warmCardSurface(
            shape = shape,
            accentBorder = accentBorder,
            elevation = elevation,
        ),
        content = content,
    )
}
