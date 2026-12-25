package com.pendentai.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pendentai.hardware.AgentVisualState
import com.pendentai.theme.Alabaster

/**
 * Sculptural pearl-white frosted voice orb mirrored 1:1 to the future pendant LED.
 * - Live voice-reactive halo scales smoothly with `micLevel` (0f..1f) while listening
 * - Instant scale(0.95f) press feedback on pointer-down + causal haptic tick
 * - Smooth color morph across all 8 states using strong ease-out
 */
@Composable
fun PearlOrb(
    state: AgentVisualState,
    micLevel: Float = 0f,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current

    val targetDot = when (state) {
        AgentVisualState.IDLE -> Color(0xFF9B958B)
        AgentVisualState.AMBIENT -> Alabaster.AmbientSage
        AgentVisualState.LISTENING -> Alabaster.Terracotta
        AgentVisualState.THINKING -> Color(0xFF6B655D)
        AgentVisualState.CONFIRM -> Alabaster.Terracotta
        AgentVisualState.SUCCESS -> Alabaster.Sage
        AgentVisualState.MUTED -> Alabaster.Danger
        AgentVisualState.ERROR -> Alabaster.Danger
    }

    val dotColor by animateColorAsState(
        targetValue = targetDot,
        animationSpec = tween(220, easing = PendentMotion.EaseOutStrong),
        label = "orbDot",
    )

    val label = when (state) {
        AgentVisualState.IDLE -> "SPEAK"
        AgentVisualState.AMBIENT -> "AMBIENT"
        AgentVisualState.LISTENING -> "LISTENING"
        AgentVisualState.THINKING -> "THINKING"
        AgentVisualState.CONFIRM -> "REVIEW"
        AgentVisualState.SUCCESS -> "DONE"
        AgentVisualState.MUTED -> "MUTED"
        AgentVisualState.ERROR -> "RETRY"
    }

    val animateLoop = state == AgentVisualState.AMBIENT ||
        state == AgentVisualState.THINKING ||
        state == AgentVisualState.CONFIRM

    val infinite = rememberInfiniteTransition(label = "orbBreath")
    val breath by infinite.animateFloat(
        initialValue = 1f,
        targetValue = if (animateLoop) 1.07f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (state == AgentVisualState.THINKING) 850 else 2500,
                easing = EaseInOut,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "orbBreathScale",
    )

    val reactiveLevel by animateFloatAsState(
        targetValue = if (state == AgentVisualState.LISTENING) micLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = PendentMotion.calmSpring(),
        label = "micHalo",
    )

    val haloScale = if (state == AgentVisualState.LISTENING) {
        1.04f + reactiveLevel * 0.24f
    } else {
        breath
    }

    Box(
        modifier = modifier.size(204.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(204.dp)
                .graphicsLayer {
                    scaleX = haloScale
                    scaleY = haloScale
                }
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            dotColor.copy(alpha = if (state == AgentVisualState.LISTENING) 0.22f + reactiveLevel * 0.22f else 0.20f),
                            Color.Transparent,
                        )
                    ),
                    shape = CircleShape,
                ),
        )

        // Soft warm contact shadow resting gently beneath the porcelain orb
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .size(width = 114.dp, height = 22.dp)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Alabaster.WarmShadow.copy(alpha = 0.14f),
                            Color.Transparent,
                        ),
                    ),
                    shape = CircleShape,
                ),
        )

        Box(
            modifier = Modifier
                .size(152.dp)
                .graphicsLayer {
                    val s = if (state == AgentVisualState.LISTENING) 1f + reactiveLevel * 0.045f else 1f
                    scaleX = s
                    scaleY = s
                }
                .shadow(
                    elevation = 14.dp,
                    shape = CircleShape,
                    ambientColor = Alabaster.WarmShadow.copy(alpha = 0.16f),
                    spotColor = dotColor.copy(alpha = 0.14f),
                )
                .clip(CircleShape)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFAFFFFFF),
                            Color(0xE8FAF7F0),
                            Color(0xD8EDE5D7),
                            dotColor.copy(alpha = 0.18f),
                        ),
                    ),
                )
                .border(
                    width = 1.5.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Alabaster.SpecularEdgeTop,
                            Color(0xB8FFFFFF),
                            dotColor.copy(alpha = 0.30f),
                        ),
                    ),
                    shape = CircleShape,
                )
                .pressableScale(pressedScale = 0.95f) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(dotColor.copy(alpha = 0.32f), Color.Transparent),
                            ),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .background(dotColor, CircleShape),
                    )
                }
                Text(
                    text = label,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 2.sp,
                    color = Alabaster.InkPrimary,
                )
            }
        }
    }
}
