package com.pendentai.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pendentai.data.local.ActionRequestEntity
import com.pendentai.hardware.AgentVisualState
import com.pendentai.theme.Alabaster
import com.pendentai.theme.EditorialSerif
import com.pendentai.ui.AppViewModel
import com.pendentai.ui.components.EditActionDialog
import com.pendentai.ui.components.PearlOrb
import com.pendentai.ui.components.PendentMotion
import com.pendentai.ui.components.WarmCard
import com.pendentai.ui.components.pressableScale
import com.pendentai.ui.components.warmDarkPillSurface
import com.pendentai.ui.components.warmPillSurface
import java.time.LocalTime

@Composable
fun HomeScreen(
    vm: AppViewModel,
    onOpenActivity: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val visualState by vm.visualState.collectAsState()
    val settings by vm.settings.collectAsState()
    val statusMsg by vm.statusMessage.collectAsState()
    val timingStrip by vm.lastTimingStrip.collectAsState()
    val pending by vm.pendingActions.collectAsState()
    val searchResults by vm.searchResults.collectAsState()
    val followUpHint by vm.followUpHint.collectAsState()
    val micLevel by vm.micLevel.collectAsState()

    var showTimings by remember { mutableStateOf(false) }
    var showTypeDialog by remember { mutableStateOf(false) }
    var typedCommand by remember { mutableStateOf("") }
    var editingPending by remember { mutableStateOf<ActionRequestEntity?>(null) }

    val greeting = remember {
        when (LocalTime.now().hour) {
            in 4..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
    }

    val modeLabel = when {
        settings.micMuted -> "Muted"
        settings.ambientEnabled -> "Ambient"
        else -> "Direct"
    }
    val modeDot = when {
        settings.micMuted -> Alabaster.Danger
        settings.ambientEnabled -> Alabaster.AmbientSage
        visualState == AgentVisualState.LISTENING -> Alabaster.Terracotta
        else -> Color(0xFF9B958B)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = 108.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Calm header: brand + greeting on left, mode & mute pills on right
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "PendentAI",
                    fontFamily = EditorialSerif,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.4).sp,
                    color = Alabaster.InkPrimary,
                )
                Text(
                    text = if (pending.isNotEmpty()) "$greeting · ${pending.size} pending" else greeting,
                    fontSize = 13.5.sp,
                    color = Alabaster.InkSubtle,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .warmPillSurface(elevation = 4.dp)
                        .pressableScale {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            vm.toggleAmbient()
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(modeDot, CircleShape),
                        )
                        Text(
                            text = modeLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = Alabaster.InkSecondary,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .then(
                            if (settings.micMuted) {
                                Modifier
                                    .clip(CircleShape)
                                    .background(Alabaster.Danger)
                            } else {
                                Modifier.warmPillSurface(shape = CircleShape, elevation = 4.dp)
                            },
                        )
                        .pressableScale {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            vm.toggleMute()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (settings.micMuted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                        contentDescription = "Toggle Mute",
                        tint = if (settings.micMuted) Color.White else Alabaster.InkSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f, fill = true))
        Spacer(modifier = Modifier.height(28.dp))

        // Live audio-reactive sculptural pearl orb
        PearlOrb(
            state = visualState,
            micLevel = micLevel,
            onClick = { vm.onOrbTapped() },
        )

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = statusMsg,
            fontFamily = EditorialSerif,
            fontSize = 18.5.sp,
            fontWeight = FontWeight.Normal,
            lineHeight = 24.sp,
            color = Alabaster.InkPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 18.dp),
        )

        if (!followUpHint.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Reply e.g. “4 PM” or “skip it”",
                fontSize = 12.sp,
                color = Alabaster.Terracotta,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Quiet utility row: Today briefing + Type composer + collapsible timing readout
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .warmPillSurface(elevation = 4.dp)
                    .pressableScale {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.showTodayBriefing()
                    },
            ) {
                Text(
                    text = "Today",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Alabaster.InkSecondary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            Box(
                modifier = Modifier
                    .warmPillSurface(elevation = 4.dp)
                    .pressableScale { showTypeDialog = true },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Keyboard,
                        contentDescription = "Type command",
                        tint = Alabaster.InkSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Type",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Alabaster.InkSecondary,
                    )
                }
            }

            if (!timingStrip.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .warmPillSurface(elevation = 3.dp)
                        .pressableScale { showTimings = !showTimings },
                ) {
                    Text(
                        text = if (showTimings) "Hide timing" else "Details",
                        fontSize = 12.sp,
                        color = Alabaster.InkSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showTimings && !timingStrip.isNullOrBlank(),
            enter = fadeIn(tween(180, easing = PendentMotion.EaseOutStrong)) + expandVertically(),
            exit = fadeOut(tween(140)) + shrinkVertically(),
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Alabaster.SurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Text(
                    text = timingStrip.orEmpty(),
                    fontSize = 11.5.sp,
                    color = Alabaster.InkSecondary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        // Grounded read-only local memory search answers
        AnimatedVisibility(
            visible = searchResults.isNotEmpty(),
            enter = fadeIn(tween(200, easing = PendentMotion.EaseOutStrong)) + expandVertically(),
            exit = fadeOut(tween(140)) + shrinkVertically(),
        ) {
            WarmCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "FROM YOUR MEMORY",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp,
                            color = Alabaster.Sage,
                        )
                        Text(
                            text = "Clear",
                            fontSize = 12.sp,
                            color = Alabaster.InkMuted,
                            modifier = Modifier.clickable { vm.clearSearchResults() },
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    searchResults.forEach { hit ->
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(
                                text = "${hit.kind} · ${hit.title}",
                                fontFamily = EditorialSerif,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Alabaster.InkPrimary,
                            )
                            if (hit.subtitle.isNotBlank()) {
                                Text(
                                    text = hit.subtitle,
                                    fontSize = 13.5.sp,
                                    color = Alabaster.InkMuted,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Top pending approval card
        pending.firstOrNull()?.let { item ->
            WarmCard(
                accentBorder = true,
                elevation = 10.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(Alabaster.Terracotta, CircleShape),
                            )
                            Text(
                                text = "Needs approval" + if (pending.size > 1) " (${pending.size})" else "",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Alabaster.Terracotta,
                            )
                        }
                        item.date?.let {
                            Text(text = it, fontSize = 12.sp, color = Alabaster.InkSubtle)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = item.task ?: item.eventType,
                        fontFamily = EditorialSerif,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Alabaster.InkPrimary,
                    )
                    Text(
                        text = item.confirmationReason ?: "Tap to confirm",
                        fontSize = 13.5.sp,
                        color = Alabaster.InkMuted,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .warmDarkPillSurface(elevation = 6.dp)
                                .pressableScale(pressedScale = 0.96f) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    vm.approveAction(item.requestId)
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Approve",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Alabaster.Surface,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .warmPillSurface(elevation = 3.dp)
                                .pressableScale(pressedScale = 0.95f) { editingPending = item }
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Edit",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Alabaster.InkPrimary,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .pressableScale(pressedScale = 0.95f) { vm.dismissAction(item.requestId) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Skip",
                                fontSize = 12.5.sp,
                                color = Alabaster.InkSecondary,
                            )
                        }
                    }
                    if (pending.size > 1) {
                        Text(
                            text = "View all ${pending.size} in Log ›",
                            fontSize = 12.sp,
                            color = Alabaster.InkMuted,
                            modifier = Modifier
                                .padding(top = 8.dp)
                                .clickable { onOpenActivity() },
                        )
                    }
                }
            }
        }
    }

    // Shared Edit & Approve modal right on Home
    editingPending?.let { pendingItem ->
        EditActionDialog(
            item = pendingItem,
            onDismiss = { editingPending = null },
            onSaveAndApprove = { task, date, time, person ->
                vm.approveAction(
                    requestId = pendingItem.requestId,
                    date = date,
                    time = time,
                    task = task,
                    person = person,
                )
                editingPending = null
            },
        )
    }

    // Silent-situation quick composer modal
    if (showTypeDialog) {
        Dialog(onDismissRequest = { showTypeDialog = false }) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Alabaster.Surface,
                border = BorderStroke(1.dp, Alabaster.Border),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "Type a command",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Alabaster.InkPrimary,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = typedCommand,
                        onValueChange = { typedCommand = it },
                        placeholder = {
                            Text("e.g. Remind me to call Rahul at 6 PM", fontSize = 13.sp, color = Alabaster.InkSubtle)
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Alabaster.InkPrimary,
                            unfocusedBorderColor = Alabaster.Border,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val cmd = typedCommand.trim()
                                if (cmd.isNotEmpty()) {
                                    vm.sendTextCommand(cmd)
                                    typedCommand = ""
                                    showTypeDialog = false
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Alabaster.InkPrimary,
                                contentColor = Alabaster.Surface,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Run", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Button(
                            onClick = { showTypeDialog = false },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Alabaster.SurfaceVariant,
                                contentColor = Alabaster.InkSecondary,
                            ),
                        ) {
                            Text("Cancel", fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }
}
