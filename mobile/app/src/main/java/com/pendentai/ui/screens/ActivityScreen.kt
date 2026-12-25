package com.pendentai.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pendentai.data.local.ActionRequestEntity
import com.pendentai.theme.Alabaster
import com.pendentai.theme.EditorialSerif
import com.pendentai.ui.AppViewModel
import com.pendentai.ui.components.EditActionDialog
import com.pendentai.ui.components.WarmCard
import com.pendentai.ui.components.pressableScale
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun ActivityScreen(vm: AppViewModel) {
    val haptics = LocalHapticFeedback.current
    val actions by vm.allActions.collectAsState()
    var showIgnored by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<ActionRequestEntity?>(null) }

    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val yesterday = remember { today.minusDays(1) }

    val visibleActions = remember(actions) {
        actions.filter { it.status != "ignored" && it.status != "duplicate" }
    }
    val ignoredActions = remember(actions) {
        actions.filter { it.status == "ignored" || it.status == "duplicate" }
    }

    val grouped = remember(visibleActions) {
        visibleActions.groupBy { item ->
            val d = Instant.ofEpochMilli(item.createdAtMs).atZone(zone).toLocalDate()
            when (d) {
                today -> "Today"
                yesterday -> "Yesterday"
                else -> "Earlier"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .padding(top = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Activity",
                fontFamily = EditorialSerif,
                fontSize = 28.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
                color = Alabaster.InkPrimary,
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Alabaster.SurfaceVariant,
            ) {
                Text(
                    text = "${visibleActions.size} actions",
                    fontSize = 12.sp,
                    color = Alabaster.InkSecondary,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (actions.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(bottom = 80.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Outlined.History,
                    contentDescription = null,
                    tint = Alabaster.InkSubtle.copy(alpha = 0.6f),
                    modifier = Modifier.size(34.dp),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text("Nothing logged yet", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Alabaster.InkPrimary)
                Spacer(modifier = Modifier.height(3.dp))
                Text("Tap the orb on Home and speak your first command.", fontSize = 12.5.sp, color = Alabaster.InkMuted)
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 108.dp),
            ) {
                listOf("Today", "Yesterday", "Earlier").forEach { section ->
                    val rows = grouped[section].orEmpty()
                    if (rows.isNotEmpty()) {
                        item(key = "hdr_$section") {
                            Text(
                                text = section.uppercase(),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.sp,
                                color = Alabaster.InkSubtle,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 2.dp),
                            )
                        }
                        items(rows, key = { it.requestId }) { item ->
                            ActionCard(
                                item = item,
                                onApprove = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    vm.approveAction(item.requestId)
                                },
                                onEdit = { editingItem = item },
                                onDismiss = { vm.dismissAction(item.requestId) },
                                onUndo = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    vm.undoAction(item.requestId)
                                },
                            )
                        }
                    }
                }

                // Collapsed ignored/duplicate drawer so real actions stand out cleanly
                if (ignoredActions.isNotEmpty()) {
                    item(key = "ignored_toggle") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Alabaster.SurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .pressableScale { showIgnored = !showIgnored },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${ignoredActions.size} ignored or duplicate",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Alabaster.InkSecondary,
                                )
                                Text(
                                    text = if (showIgnored) "Hide" else "Show",
                                    fontSize = 12.sp,
                                    color = Alabaster.InkMuted,
                                )
                            }
                        }
                    }
                    item(key = "ignored_body") {
                        AnimatedVisibility(
                            visible = showIgnored,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically(),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ignoredActions.forEach { ig ->
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = Color(0xFFF2EFE8),
                                        border = BorderStroke(1.dp, Alabaster.Border),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(
                                                text = "${ig.status.replaceFirstChar { it.uppercase() }} · ${ig.confirmationReason ?: ig.intentCategory}",
                                                fontSize = 11.5.sp,
                                                color = Alabaster.InkMuted,
                                            )
                                            if (ig.transcript.isNotBlank()) {
                                                Text(
                                                    text = "“${ig.transcript}”",
                                                    fontSize = 12.5.sp,
                                                    color = Alabaster.InkSecondary,
                                                    modifier = Modifier.padding(top = 2.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Shared Edit & Approve dialog for pending cards
    editingItem?.let { item ->
        EditActionDialog(
            item = item,
            onDismiss = { editingItem = null },
            onSaveAndApprove = { task, date, time, person ->
                vm.approveAction(
                    requestId = item.requestId,
                    date = date,
                    time = time,
                    task = task,
                    person = person,
                )
                editingItem = null
            },
        )
    }
}

@Composable
private fun ActionCard(
    item: ActionRequestEntity,
    onApprove: () -> Unit,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
    onUndo: () -> Unit,
) {
    val statusColor = when (item.status) {
        "executed" -> Alabaster.Sage
        "pending" -> Alabaster.Terracotta
        "rejected", "failed" -> Alabaster.Danger
        else -> Alabaster.InkMuted
    }
    val borderColor = if (item.status == "pending") Alabaster.Terracotta.copy(alpha = 0.42f) else Alabaster.Border

    WarmCard(
        accentBorder = item.status == "pending",
        elevation = if (item.status == "pending") 10.dp else 8.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.status.replaceFirstChar { it.uppercase() },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                )
                Text(
                    text = "${item.sourceMode} · ${(item.confidence * 100).toInt()}%",
                    fontSize = 12.sp,
                    color = Alabaster.InkSubtle,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = item.task ?: item.eventType.replace('_', ' '),
                fontFamily = EditorialSerif,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = Alabaster.InkPrimary,
            )
            val meta = listOfNotNull(item.date, item.time, item.person).joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(text = meta, fontSize = 13.5.sp, color = Alabaster.InkMuted)
            }
            if (!item.notes.isNullOrBlank()) {
                Text(
                    text = item.notes,
                    fontSize = 12.sp,
                    color = Alabaster.InkSecondary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (!item.confirmationReason.isNullOrBlank() && item.status in setOf("executed", "failed")) {
                Text(
                    text = item.confirmationReason,
                    fontSize = 12.sp,
                    fontWeight = if (item.status == "failed") FontWeight.Medium else FontWeight.Normal,
                    color = if (item.status == "failed") Alabaster.Danger else Alabaster.Sage,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            if (item.transcript.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "“${item.transcript}”",
                    fontSize = 12.sp,
                    color = Alabaster.InkSubtle,
                    modifier = Modifier
                        .background(Alabaster.Background, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }

            when (item.status) {
                "pending" -> {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onApprove,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Alabaster.Terracotta, contentColor = Color.White),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Approve", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Button(
                            onClick = onEdit,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Alabaster.SurfaceVariant, contentColor = Alabaster.InkPrimary),
                        ) {
                            Text("Edit", fontSize = 12.sp)
                        }
                        Button(
                            onClick = onDismiss,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Alabaster.SurfaceVariant, contentColor = Alabaster.InkSecondary),
                        ) {
                            Text("Skip", fontSize = 12.sp)
                        }
                    }
                }
                "executed" -> if (item.linkedItemId != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Undo",
                        fontSize = 12.sp,
                        color = Alabaster.InkMuted,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable { onUndo() },
                    )
                }
            }
        }
    }
}
