package com.pendentai.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Inbox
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pendentai.theme.Alabaster
import com.pendentai.theme.EditorialSerif
import com.pendentai.ui.AppViewModel
import com.pendentai.ui.components.PendentMotion
import com.pendentai.ui.components.pressableScale

private enum class MemoryTab(val label: String, val emptyHint: String) {
    REMIND("Remind", "Say “Remind me to call home at 7 PM” to add one."),
    TASKS("Tasks", "Say “Add a task to review slides” or tap + above."),
    NOTES("Notes", "Say “Take a note...” to save a thought locally."),
    CAL("Cal", "Say “Schedule a meeting tomorrow at 4 PM”."),
}

@Composable
fun MemoryScreen(vm: AppViewModel) {
    val haptics = LocalHapticFeedback.current
    var tab by remember { mutableStateOf(MemoryTab.REMIND) }
    var query by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }

    val reminders by vm.reminders.collectAsState()
    val tasks by vm.tasks.collectAsState()
    val notes by vm.notes.collectAsState()
    val calendar by vm.calendarEvents.collectAsState()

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
                text = "Memory",
                fontFamily = EditorialSerif,
                fontSize = 28.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
                color = Alabaster.InkPrimary,
            )
            if (tab != MemoryTab.CAL) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Alabaster.InkPrimary)
                        .pressableScale(pressedScale = 0.92f) { showAddDialog = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = "Add item",
                        tint = Alabaster.Surface,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Pill segmented selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(999.dp))
                .background(Alabaster.SurfaceVariant)
                .padding(4.dp),
        ) {
            MemoryTab.entries.forEach { t ->
                val selected = t == tab
                val bg by animateColorAsState(
                    targetValue = if (selected) Alabaster.Surface else Color.Transparent,
                    animationSpec = tween(170, easing = PendentMotion.EaseOutStrong),
                    label = "memTabBg",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(bg)
                        .pressableScale(pressedScale = 0.96f) {
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                tab = t
                            }
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = t.label,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) Alabaster.InkPrimary else Alabaster.InkMuted,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Filter ${tab.label.lowercase()}…", fontSize = 13.sp, color = Alabaster.InkSubtle) },
            singleLine = true,
            shape = RoundedCornerShape(999.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Alabaster.Surface,
                unfocusedContainerColor = Alabaster.Surface,
                focusedBorderColor = Alabaster.InkPrimary,
                unfocusedBorderColor = Alabaster.Border,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(10.dp))

        val q = query.trim().lowercase()
        val isEmpty = when (tab) {
            MemoryTab.REMIND -> reminders.none { q.isEmpty() || it.title.lowercase().contains(q) }
            MemoryTab.TASKS -> tasks.none { q.isEmpty() || it.title.lowercase().contains(q) }
            MemoryTab.NOTES -> notes.none { q.isEmpty() || it.title.lowercase().contains(q) || it.body.lowercase().contains(q) }
            MemoryTab.CAL -> calendar.none { q.isEmpty() || it.title.lowercase().contains(q) }
        }

        if (isEmpty) {
            Column(
                modifier = Modifier.fillMaxSize().padding(bottom = 84.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Inbox,
                    contentDescription = null,
                    tint = Alabaster.InkSubtle.copy(alpha = 0.55f),
                    modifier = Modifier.size(32.dp),
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (q.isEmpty()) "No ${tab.label.lowercase()} yet" else "No matches for “$query”",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Alabaster.InkPrimary,
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(tab.emptyHint, fontSize = 12.sp, color = Alabaster.InkMuted)
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(9.dp),
                contentPadding = PaddingValues(bottom = 108.dp),
            ) {
                when (tab) {
                    MemoryTab.REMIND -> {
                        val filtered = reminders.filter { q.isEmpty() || it.title.lowercase().contains(q) }
                        items(filtered, key = { it.id }) { r ->
                            MemoryRowCard(
                                title = r.title,
                                subtitle = listOfNotNull(r.dueDate, r.dueTime, r.person).joinToString(" · ").ifEmpty { "No time set" },
                                done = r.status == "done",
                                dotColor = if (r.status == "done") Alabaster.Sage else Alabaster.Terracotta,
                                actionLabel = if (!r.dueTime.isNullOrBlank() && r.status != "done") "Alarm" else null,
                                onAction = { vm.openClockAlarm(r.title, r.dueTime) },
                                onToggle = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    vm.toggleReminderDone(r)
                                },
                            )
                        }
                    }
                    MemoryTab.TASKS -> {
                        val filtered = tasks.filter { q.isEmpty() || it.title.lowercase().contains(q) }
                        items(filtered, key = { it.id }) { t ->
                            MemoryRowCard(
                                title = t.title,
                                subtitle = listOfNotNull(t.dueDate, t.priority, t.person).joinToString(" · "),
                                done = t.status == "done",
                                dotColor = if (t.priority == "high") Alabaster.Terracotta else Alabaster.InkPrimary,
                                onToggle = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    vm.toggleTaskDone(t)
                                },
                            )
                        }
                    }
                    MemoryTab.NOTES -> {
                        val filtered = notes.filter {
                            q.isEmpty() || it.title.lowercase().contains(q) || it.body.lowercase().contains(q)
                        }
                        items(filtered, key = { it.id }) { n ->
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = Alabaster.Surface,
                                border = BorderStroke(1.dp, Alabaster.Border),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(n.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Alabaster.InkPrimary)
                                    if (n.body != n.title) {
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(n.body, fontSize = 12.5.sp, color = Alabaster.InkMuted)
                                    }
                                }
                            }
                        }
                    }
                    MemoryTab.CAL -> {
                        val filtered = calendar.filter { q.isEmpty() || it.title.lowercase().contains(q) }
                        items(filtered, key = { it.id }) { c ->
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = Alabaster.Surface,
                                border = BorderStroke(1.dp, Alabaster.Border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .pressableScale { vm.openCalendarEvent(c.androidEventId) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(c.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Alabaster.InkPrimary)
                                        Text(
                                            text = listOfNotNull(c.eventDate, c.eventTime, "${c.durationMinutes} min").joinToString(" · "),
                                            fontSize = 12.sp,
                                            color = Alabaster.InkMuted,
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = Alabaster.SurfaceVariant,
                                    ) {
                                        Text(
                                            text = if (c.androidEventId != null) "Open" else "Local",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Alabaster.InkSecondary,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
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

    // Manual Quick-Add dialog for Reminders / Tasks / Notes
    if (showAddDialog) {
        var titleInput by remember { mutableStateOf("") }
        var dateInput by remember { mutableStateOf("") }
        var timeInput by remember { mutableStateOf("") }

        Dialog(onDismissRequest = { showAddDialog = false }) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Alabaster.Surface,
                border = BorderStroke(1.dp, Alabaster.Border),
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = when (tab) {
                            MemoryTab.REMIND -> "New Reminder"
                            MemoryTab.TASKS -> "New Task"
                            else -> "New Note"
                        },
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Alabaster.InkPrimary,
                    )
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        placeholder = { Text("Title…", fontSize = 13.sp, color = Alabaster.InkSubtle) },
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Alabaster.InkPrimary, unfocusedBorderColor = Alabaster.Border),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (tab == MemoryTab.REMIND || tab == MemoryTab.TASKS) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = dateInput,
                                onValueChange = { dateInput = it },
                                label = { Text("YYYY-MM-DD", fontSize = 11.sp) },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Alabaster.InkPrimary, unfocusedBorderColor = Alabaster.Border),
                                modifier = Modifier.weight(1.2f),
                            )
                            if (tab == MemoryTab.REMIND) {
                                OutlinedTextField(
                                    value = timeInput,
                                    onValueChange = { timeInput = it },
                                    label = { Text("HH:MM", fontSize = 11.sp) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Alabaster.InkPrimary, unfocusedBorderColor = Alabaster.Border),
                                    modifier = Modifier.weight(0.9f),
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val t = titleInput.trim()
                                if (t.isNotEmpty()) {
                                    when (tab) {
                                        MemoryTab.REMIND -> vm.addManualReminder(t, dateInput.trim(), timeInput.trim())
                                        MemoryTab.TASKS -> vm.addManualTask(t, dateInput.trim())
                                        else -> vm.addQuickNote(t)
                                    }
                                    showAddDialog = false
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Alabaster.InkPrimary, contentColor = Alabaster.Surface),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Save", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Button(
                            onClick = { showAddDialog = false },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Alabaster.SurfaceVariant, contentColor = Alabaster.InkSecondary),
                        ) {
                            Text("Cancel", fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryRowCard(
    title: String,
    subtitle: String,
    done: Boolean,
    dotColor: Color,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onToggle: () -> Unit,
) {
    val circleFill by animateColorAsState(
        targetValue = if (done) Alabaster.Sage else Color.Transparent,
        animationSpec = tween(160, easing = PendentMotion.EaseOutStrong),
        label = "checkFill",
    )
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Alabaster.Surface,
        border = BorderStroke(1.dp, Alabaster.Border),
        modifier = Modifier
            .fillMaxWidth()
            .pressableScale(pressedScale = 0.98f) { onToggle() },
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .background(circleFill, CircleShape)
                    .border(1.8.dp, if (done) Alabaster.Sage else dotColor, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (done) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontFamily = EditorialSerif,
                    fontSize = 17.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (done) Alabaster.InkMuted else Alabaster.InkPrimary,
                    textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
                )
                Text(
                    text = subtitle,
                    fontSize = 13.5.sp,
                    color = Alabaster.InkMuted,
                )
            }
            if (actionLabel != null && onAction != null) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Alabaster.SurfaceVariant,
                    modifier = Modifier.pressableScale(pressedScale = 0.94f) { onAction() },
                ) {
                    Text(
                        text = actionLabel,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Alabaster.InkSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}
