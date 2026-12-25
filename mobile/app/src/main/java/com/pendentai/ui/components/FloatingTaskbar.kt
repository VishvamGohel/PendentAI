package com.pendentai.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Dehaze
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pendentai.theme.Alabaster
import com.pendentai.theme.EditorialSerif

enum class AppTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.RadioButtonChecked),
    ACTIVITY("Log", Icons.Outlined.Dehaze),
    MEMORY("Memory", Icons.Outlined.CheckBox),
    SETTINGS("Prefs", Icons.Outlined.Tune),
}

/**
 * Floating, rounded, translucent ivory pill taskbar with:
 * - instant pointer-down scale(0.95f) press feedback
 * - delicate terracotta badge dot on Log when pending approvals exist
 * - causal haptic tick on tab switch
 */
@Composable
fun FloatingTaskbar(
    activeTab: AppTab,
    pendingCount: Int = 0,
    onSelect: (AppTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 12.dp,
                    shape = RoundedCornerShape(999.dp),
                    ambientColor = Alabaster.WarmShadow.copy(alpha = 0.16f),
                    spotColor = Alabaster.WarmShadow.copy(alpha = 0.11f),
                )
                .clip(RoundedCornerShape(999.dp))
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(Alabaster.NavGlass, Alabaster.NavGlassBottom),
                    ),
                )
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        colors = listOf(Alabaster.SpecularEdgeTop, Alabaster.SpecularEdgeBottom.copy(alpha = 0.55f)),
                    ),
                    shape = RoundedCornerShape(999.dp),
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    val pillModifier = if (selected) {
                        Modifier.warmDarkPillSurface(elevation = 5.dp)
                    } else {
                        Modifier.clip(RoundedCornerShape(999.dp))
                    }
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) Alabaster.Surface else Alabaster.InkSubtle,
                        animationSpec = tween(160, easing = PendentMotion.EaseOutStrong),
                        label = "navContent",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .then(pillModifier)
                            .pressableScale(pressedScale = 0.94f) {
                                if (!selected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(tab)
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = contentColor,
                                modifier = Modifier.size(20.dp),
                            )
                            if (tab == AppTab.ACTIVITY && pendingCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .offset(x = 5.dp, y = (-2).dp)
                                        .size(7.dp)
                                        .background(Alabaster.Terracotta, CircleShape),
                                )
                            }
                        }
                        Text(
                            text = tab.label,
                            fontFamily = EditorialSerif,
                            color = contentColor,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            letterSpacing = 0.1.sp,
                            lineHeight = 13.sp,
                        )
                    }
                }
            }
        }
    }
}
