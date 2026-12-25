package com.pendentai.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.pendentai.data.local.ActionRequestEntity
import com.pendentai.theme.Alabaster
import com.pendentai.theme.CleanSans
import com.pendentai.theme.EditorialSerif

/** Shared Edit & Approve modal reused identically on Home and Activity (Log). */
@Composable
fun EditActionDialog(
    item: ActionRequestEntity,
    onDismiss: () -> Unit,
    onSaveAndApprove: (task: String?, date: String?, time: String?, person: String?) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var taskInput by remember(item.requestId) { mutableStateOf(item.task.orEmpty()) }
    var dateInput by remember(item.requestId) { mutableStateOf(item.date.orEmpty()) }
    var timeInput by remember(item.requestId) { mutableStateOf(item.time.orEmpty()) }
    var personInput by remember(item.requestId) { mutableStateOf(item.person.orEmpty()) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Alabaster.Surface,
            border = BorderStroke(1.dp, Alabaster.Border),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Edit & Approve",
                    fontFamily = EditorialSerif,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Alabaster.InkPrimary,
                )
                OutlinedTextField(
                    value = taskInput,
                    onValueChange = { taskInput = it },
                    label = { Text("Title", fontFamily = CleanSans, fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Alabaster.InkPrimary,
                        unfocusedBorderColor = Alabaster.Border,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dateInput,
                        onValueChange = { dateInput = it },
                        label = { Text("YYYY-MM-DD", fontFamily = CleanSans, fontSize = 11.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Alabaster.InkPrimary,
                            unfocusedBorderColor = Alabaster.Border,
                        ),
                        modifier = Modifier.weight(1.2f),
                    )
                    OutlinedTextField(
                        value = timeInput,
                        onValueChange = { timeInput = it },
                        label = { Text("HH:MM", fontFamily = CleanSans, fontSize = 11.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Alabaster.InkPrimary,
                            unfocusedBorderColor = Alabaster.Border,
                        ),
                        modifier = Modifier.weight(0.9f),
                    )
                }
                OutlinedTextField(
                    value = personInput,
                    onValueChange = { personInput = it },
                    label = { Text("Person (optional)", fontFamily = CleanSans, fontSize = 12.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Alabaster.InkPrimary,
                        unfocusedBorderColor = Alabaster.Border,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSaveAndApprove(
                                taskInput.trim().ifBlank { null },
                                dateInput.trim().ifBlank { null },
                                timeInput.trim().ifBlank { null },
                                personInput.trim().ifBlank { null },
                            )
                        },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Alabaster.Terracotta,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Save & Approve", fontFamily = CleanSans, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Alabaster.SurfaceVariant,
                            contentColor = Alabaster.InkSecondary,
                        ),
                    ) {
                        Text("Cancel", fontFamily = CleanSans, fontSize = 12.5.sp)
                    }
                }
            }
        }
    }
}
