package com.pendentai.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey val id: String,
    val title: String,
    val dueDate: String? = null,
    val dueTime: String? = null,
    val person: String? = null,
    val notes: String? = null,
    val status: String = "open", // open | done
    val sourceRequestId: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val dueDate: String? = null,
    val priority: String = "normal",
    val person: String? = null,
    val status: String = "open",
    val sourceRequestId: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val body: String,
    val sourceRequestId: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "calendar_links")
data class CalendarLinkEntity(
    @PrimaryKey val id: String,
    val androidEventId: Long? = null,
    val title: String,
    val eventDate: String? = null,
    val eventTime: String? = null,
    val durationMinutes: Int = 30,
    val person: String? = null,
    val status: String = "scheduled",
    val sourceRequestId: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "action_requests")
data class ActionRequestEntity(
    @PrimaryKey val requestId: String,
    val idempotencyKey: String,
    val eventType: String,
    val sourceMode: String,
    val intentCategory: String,
    val transcript: String,
    val task: String? = null,
    val person: String? = null,
    val date: String? = null,
    val time: String? = null,
    val notes: String? = null,
    val durationMinutes: Int? = null,
    val priority: String = "normal",
    val confidence: Float = 0f,
    val riskLevel: String = "low",
    val requiresConfirmation: Boolean = true,
    val confirmationReason: String? = null,
    val status: String = "pending", // pending | executed | rejected | ignored | duplicate | undone
    val linkedItemId: String? = null,
    val latencyMs: Int = 0,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "audit_logs")
data class AuditLogEntity(
    @PrimaryKey val id: String,
    val requestId: String,
    val actor: String,
    val toolName: String,
    val action: String,
    val outcome: String,
    val detail: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
)
