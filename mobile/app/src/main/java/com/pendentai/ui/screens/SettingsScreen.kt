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
import androidx.compose.ui.draw.clip
import com.pendentai.ui.components.pressableScale
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pendentai.theme.Alabaster
import com.pendentai.theme.EditorialSerif
import com.pendentai.ui.AppViewModel

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val settings by vm.settings.collectAsState()
    var urlInput by remember(settings.backendUrl) { mutableStateOf(settings.backendUrl) }
    var tokenInput by remember(settings.deviceToken) { mutableStateOf(settings.deviceToken) }
    var connStatus by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 14.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Preferences",
            fontFamily = EditorialSerif,
            fontSize = 28.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.4).sp,
            color = Alabaster.InkPrimary,
        )

        // Listening & Privacy
        val speakerEnrolled by vm.speakerEnrolled.collectAsState()
        val enrollStep by vm.enrollStep.collectAsState()
        val enrollPrompts by vm.enrollPrompts.collectAsState()
        val enrollRecording by vm.enrollRecording.collectAsState()
        val enrollMsg by vm.enrollMessage.collectAsState()

        SettingsCard(title = "Listening & Privacy") {
            ToggleRow(
                title = "Ambient Mode",
                subtitle = "Background RAM buffer · 'Hey Pendant' wakes direct mode",
                checked = settings.ambientEnabled,
                onCheckedChange = { vm.toggleAmbient() },
                activeColor = Alabaster.AmbientSage,
            )
            HorizontalDivider(color = Alabaster.SurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
            ToggleRow(
                title = "Mute Microphone",
                subtitle = "Immediate privacy lock",
                checked = settings.micMuted,
                onCheckedChange = { vm.toggleMute() },
                activeColor = Alabaster.Danger,
            )
            HorizontalDivider(color = Alabaster.SurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Silence wait", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = Alabaster.InkPrimary)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Alabaster.SurfaceVariant)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    listOf(1000L to "1.0s", 1800L to "1.8s", 2500L to "2.5s").forEach { (ms, lbl) ->
                        val active = settings.silenceWaitMs == ms
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) Alabaster.Surface else Color.Transparent)
                                .clickable { vm.prefs.update { it.copy(silenceWaitMs = ms) } }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = lbl,
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) Alabaster.InkPrimary else Alabaster.InkMuted,
                            )
                        }
                    }
                }
            }
        }

        // Step 2: Google-Assistant-style 4-Sentence Voice Profile Trainer
        SettingsCard(title = "Voice Profile (Speaker Check)") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (speakerEnrolled) "Owner voice enrolled" else "Not enrolled yet",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (speakerEnrolled) Alabaster.Sage else Alabaster.InkSecondary,
                )
                Text(
                    text = "4 sentences · No audio saved",
                    fontSize = 11.5.sp,
                    color = Alabaster.InkSubtle,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            val activeStep = enrollStep
            if (activeStep != null && activeStep in enrollPrompts.indices) {
                // Progress dots 1..4
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    enrollPrompts.forEach { p ->
                        val color = when {
                            p.step < activeStep -> Alabaster.Sage
                            p.step == activeStep -> Alabaster.Terracotta
                            else -> Alabaster.SurfaceVariant
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .background(color, RoundedCornerShape(999.dp)),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Sentence ${activeStep + 1} of ${enrollPrompts.size}",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Alabaster.Terracotta,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "“${enrollPrompts[activeStep].text}”",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Alabaster.InkPrimary,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.toggleEnrollmentRecord() },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (enrollRecording) Alabaster.Danger else Alabaster.Terracotta,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = if (enrollRecording) "Stop" else "Record",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Button(
                        onClick = { vm.cancelVoiceEnrollment() },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Alabaster.SurfaceVariant,
                            contentColor = Alabaster.InkSecondary,
                        ),
                    ) {
                        Text("Cancel", fontSize = 12.5.sp)
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.startVoiceEnrollment() },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Alabaster.InkPrimary,
                            contentColor = Alabaster.Surface,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = if (speakerEnrolled) "Retrain Voice" else "Train My Voice",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (speakerEnrolled) {
                        Button(
                            onClick = { vm.deleteSpeakerProfile() },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Alabaster.SurfaceVariant,
                                contentColor = Alabaster.Danger,
                            ),
                        ) {
                            Text("Clear", fontSize = 12.5.sp)
                        }
                    }
                }
            }

            enrollMsg?.let {
                Spacer(modifier = Modifier.height(6.dp))
                Text(it, fontSize = 12.sp, color = Alabaster.InkSecondary)
            }
        }

        // Tool Permissions
        SettingsCard(title = "Tool Permissions") {
            ToggleRow(
                title = "Reminders auto-create",
                checked = settings.remindersAutoExecute,
                onCheckedChange = { v -> vm.prefs.update { it.copy(remindersAutoExecute = v) } },
            )
            HorizontalDivider(color = Alabaster.SurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
            ToggleRow(
                title = "Notes auto-create",
                checked = settings.notesAutoExecute,
                onCheckedChange = { v -> vm.prefs.update { it.copy(notesAutoExecute = v) } },
            )
            HorizontalDivider(color = Alabaster.SurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
            ToggleRow(
                title = "Tasks auto-create",
                checked = settings.tasksAutoExecute,
                onCheckedChange = { v -> vm.prefs.update { it.copy(tasksAutoExecute = v) } },
            )
            HorizontalDivider(color = Alabaster.SurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
            ToggleRow(
                title = "Calendar always ask",
                checked = settings.calendarAlwaysAsk,
                onCheckedChange = { v -> vm.prefs.update { it.copy(calendarAlwaysAsk = v) } },
            )
        }

        var showAdvanced by remember { mutableStateOf(false) }

        // Calm collapsible Developer & Diagnostics toggle so everyday Prefs stay quiet
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Alabaster.SurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .pressableScale { showAdvanced = !showAdvanced },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Developer & Connection",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Alabaster.InkSecondary,
                )
                Text(
                    text = if (showAdvanced) "Hide" else "Show",
                    fontSize = 12.sp,
                    color = Alabaster.InkMuted,
                )
            }
        }

        AnimatedVisibility(
            visible = showAdvanced,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                var alertStatus by remember { mutableStateOf<String?>(null) }
                val writableCalendars = remember { vm.writableCalendars() }
                val exactAlarmsOk = vm.canScheduleExactAlarms()

                // Phone Integrations Diagnostics
                SettingsCard(title = "Phone Integrations") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Writable Calendars", fontSize = 13.sp, color = Alabaster.InkMuted)
                        Text(
                            text = "${writableCalendars.size} found",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (writableCalendars.isNotEmpty()) Alabaster.Sage else Alabaster.Danger,
                        )
                    }
                    if (writableCalendars.isNotEmpty()) {
                        Text(
                            text = writableCalendars.take(2).joinToString(" · "),
                            fontSize = 11.5.sp,
                            color = Alabaster.InkSubtle,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    HorizontalDivider(color = Alabaster.SurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Exact Alarms", fontSize = 13.sp, color = Alabaster.InkMuted)
                        Text(
                            text = if (exactAlarmsOk) "Allowed" else "Fallback",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (exactAlarmsOk) Alabaster.Sage else Alabaster.Terracotta,
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { alertStatus = vm.sendTestAlert() },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Alabaster.InkPrimary,
                                contentColor = Alabaster.Surface,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Test Alert (5s)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (!exactAlarmsOk) {
                            Button(
                                onClick = { vm.openExactAlarmSettings() },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Alabaster.SurfaceVariant,
                                    contentColor = Alabaster.InkPrimary,
                                ),
                            ) {
                                Text("Allow", fontSize = 12.sp)
                            }
                        }
                    }
                    alertStatus?.let {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(it, fontSize = 12.sp, color = Alabaster.Sage)
                    }
                }

                // Backend Connection (Stage A)
                SettingsCard(title = "Backend & Storage") {
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("Backend URL", fontSize = 12.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Alabaster.InkPrimary,
                            unfocusedBorderColor = Alabaster.Border,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("X-Device-Token", fontSize = 12.sp) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Alabaster.InkPrimary,
                            unfocusedBorderColor = Alabaster.Border,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            vm.prefs.update { it.copy(backendUrl = urlInput, deviceToken = tokenInput) }
                            vm.testConnection { connStatus = it }
                        },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Alabaster.InkPrimary,
                            contentColor = Alabaster.Surface,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Save & Test", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    connStatus?.let {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = it,
                            fontSize = 12.sp,
                            color = if (it.startsWith("Connected")) Alabaster.Sage else Alabaster.Danger,
                        )
                    }
                    HorizontalDivider(color = Alabaster.SurfaceVariant, modifier = Modifier.padding(vertical = 10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Local DB", fontSize = 13.sp, color = Alabaster.InkMuted)
                        Text("SQLCipher Encrypted", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Alabaster.Sage)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Cloud Sync", fontSize = 13.sp, color = Alabaster.InkMuted)
                        Text("Off (Local-first)", fontSize = 13.sp, color = Alabaster.InkSecondary)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { vm.wipeAllLocalData() },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Alabaster.SurfaceVariant,
                            contentColor = Alabaster.Danger,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Wipe All Local Data", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Alabaster.Surface,
        border = BorderStroke(1.dp, Alabaster.Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title.uppercase(),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                color = Alabaster.InkSubtle,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    activeColor: Color = Alabaster.InkPrimary,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Alabaster.InkPrimary)
            if (subtitle != null) {
                Text(subtitle, fontSize = 13.sp, color = Alabaster.InkMuted)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Alabaster.Surface,
                checkedTrackColor = activeColor,
                uncheckedThumbColor = Alabaster.Surface,
                uncheckedTrackColor = Color(0xFFD9D4C9),
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}
