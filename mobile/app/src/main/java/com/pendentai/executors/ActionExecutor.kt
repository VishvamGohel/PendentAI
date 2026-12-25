package com.pendentai.executors

import android.content.Context
import com.pendentai.data.local.ActionRequestEntity
import com.pendentai.data.local.AuditLogEntity
import com.pendentai.data.local.CalendarLinkEntity
import com.pendentai.data.local.NoteEntity
import com.pendentai.data.local.PendentDatabase
import com.pendentai.data.local.ReminderEntity
import com.pendentai.data.local.TaskEntity
import com.pendentai.data.local.UserSettings
import com.pendentai.data.remote.ActionRequestDto
import java.util.UUID

/**
 * Local-first, allowlisted execution engine ("Hands").
 * Never fakes success: if a real Calendar write fails, status becomes "failed"
 * with the exact reason surfaced to the user.
 */
class ActionExecutor(
    private val context: Context,
    private val db: PendentDatabase,
) {
    private val allowlist = setOf(
        "create_reminder", "complete_reminder", "delete_reminder",
        "create_note", "append_note", "delete_note",
        "create_task", "complete_task", "delete_task",
        "create_calendar_event", "delete_calendar_event",
    )

    suspend fun recordAndMaybeExecute(
        dto: ActionRequestDto,
        transcript: String,
        latencyMs: Int,
        settings: UserSettings,
    ): ActionRequestEntity {
        val localDuplicate = dto.isDuplicate ||
            (dto.eventType != "none" && db.actions().hasRecentIdempotencyKey(dto.idempotencyKey))

        val isIgnored = dto.status == "ignored" || dto.eventType !in allowlist
        val needsConfirm = dto.requiresConfirmation ||
            dto.sourceMode == "ambient" ||
            dto.eventType.startsWith("delete_") ||
            dto.eventType.startsWith("complete_") ||
            (dto.eventType == "create_calendar_event" && settings.calendarAlwaysAsk)

        val initialStatus = when {
            isIgnored -> "ignored"
            localDuplicate -> "duplicate"
            needsConfirm -> "pending"
            else -> "pending"
        }

        val entity = ActionRequestEntity(
            requestId = dto.requestId,
            idempotencyKey = dto.idempotencyKey,
            eventType = dto.eventType,
            sourceMode = dto.sourceMode,
            intentCategory = dto.intentCategory,
            transcript = transcript,
            task = dto.task,
            person = dto.person,
            date = dto.date,
            time = dto.time,
            notes = dto.notes,
            durationMinutes = dto.durationMinutes,
            priority = dto.priority,
            confidence = dto.confidence,
            riskLevel = dto.riskLevel,
            requiresConfirmation = needsConfirm,
            confirmationReason = dto.confirmationReason,
            status = initialStatus,
            latencyMs = latencyMs,
        )
        db.actions().upsert(entity)

        if (initialStatus == "ignored" || initialStatus == "duplicate") {
            logAudit(entity.requestId, "policy_engine", toolOf(entity.eventType), entity.eventType, initialStatus, entity.confirmationReason)
            return entity
        }

        if (!needsConfirm && dto.status == "executed") {
            return executeNow(entity, actor = "execution_engine")
        }

        logAudit(entity.requestId, "policy_engine", toolOf(entity.eventType), entity.eventType, "pending_confirmation", entity.confirmationReason)
        return entity
    }

    suspend fun approve(
        requestId: String,
        editedDate: String? = null,
        editedTime: String? = null,
    ): ActionRequestEntity? {
        val current = db.actions().getById(requestId) ?: return null
        if (current.status != "pending") return current
        val updated = current.copy(
            date = editedDate?.ifBlank { null } ?: current.date,
            time = editedTime?.ifBlank { null } ?: current.time,
        )
        db.actions().upsert(updated)
        return executeNow(updated, actor = "owner")
    }

    suspend fun dismiss(requestId: String) {
        val current = db.actions().getById(requestId) ?: return
        db.actions().updateStatus(requestId, "rejected")
        logAudit(requestId, "owner", toolOf(current.eventType), current.eventType, "rejected", "Dismissed by user")
    }

    suspend fun undo(requestId: String) {
        val current = db.actions().getById(requestId) ?: return
        val itemId = current.linkedItemId ?: return
        when (current.eventType) {
            "create_reminder" -> {
                ReminderNotificationScheduler.cancel(context, itemId)
                db.reminders().deleteById(itemId)
            }
            "create_task" -> db.tasks().deleteById(itemId)
            "create_note" -> db.notes().deleteById(itemId)
            "create_calendar_event" -> {
                val cal = db.calendar().findByHint(current.task.orEmpty())
                CalendarExecutor.deleteEvent(context, cal?.androidEventId)
                db.calendar().deleteById(itemId)
            }
        }
        db.actions().updateStatus(requestId, "undone", itemId)
        logAudit(requestId, "owner", toolOf(current.eventType), "undo_${current.eventType}", "undone", "Reverted by user")
    }

    private suspend fun executeNow(entity: ActionRequestEntity, actor: String): ActionRequestEntity {
        var linkedId: String? = null
        var detailMsg: String? = entity.task
        var errorMsg: String? = null

        when (entity.eventType) {
            "create_reminder" -> {
                val id = "rem_${UUID.randomUUID().toString().take(12)}"
                db.reminders().upsert(
                    ReminderEntity(
                        id = id,
                        title = entity.task ?: "Reminder",
                        dueDate = entity.date,
                        dueTime = entity.time,
                        person = entity.person,
                        notes = entity.notes,
                        sourceRequestId = entity.requestId,
                    )
                )
                val schedStatus = ReminderNotificationScheduler.schedule(
                    context, id, entity.task ?: "Reminder", entity.date, entity.time
                )
                detailMsg = "${entity.task ?: "Reminder"} · $schedStatus"
                linkedId = id
            }
            "complete_reminder" -> {
                val found = db.reminders().findByHint(entity.task.orEmpty())
                if (found != null) {
                    ReminderNotificationScheduler.cancel(context, found.id)
                    db.reminders().setStatus(found.id, "done")
                    linkedId = found.id
                } else {
                    errorMsg = "No matching open reminder found."
                }
            }
            "delete_reminder" -> {
                val found = db.reminders().findByHint(entity.task.orEmpty())
                if (found != null) {
                    ReminderNotificationScheduler.cancel(context, found.id)
                    db.reminders().deleteById(found.id)
                    linkedId = found.id
                } else {
                    errorMsg = "No matching reminder found."
                }
            }
            "create_task" -> {
                val id = "tsk_${UUID.randomUUID().toString().take(12)}"
                db.tasks().upsert(
                    TaskEntity(
                        id = id,
                        title = entity.task ?: "Task",
                        dueDate = entity.date,
                        priority = entity.priority,
                        person = entity.person,
                        sourceRequestId = entity.requestId,
                    )
                )
                linkedId = id
            }
            "complete_task" -> {
                val found = db.tasks().findByHint(entity.task.orEmpty())
                if (found != null) {
                    db.tasks().setStatus(found.id, "done")
                    linkedId = found.id
                } else {
                    errorMsg = "No matching open task found."
                }
            }
            "delete_task" -> {
                val found = db.tasks().findByHint(entity.task.orEmpty())
                if (found != null) {
                    db.tasks().deleteById(found.id)
                    linkedId = found.id
                } else {
                    errorMsg = "No matching task found."
                }
            }
            "create_note" -> {
                val id = "not_${UUID.randomUUID().toString().take(12)}"
                db.notes().upsert(
                    NoteEntity(
                        id = id,
                        title = entity.task ?: "Voice note",
                        body = entity.notes ?: entity.task.orEmpty(),
                        sourceRequestId = entity.requestId,
                    )
                )
                linkedId = id
            }
            "append_note" -> {
                val latest = db.notes().latest()
                if (latest == null) {
                    val id = "not_${UUID.randomUUID().toString().take(12)}"
                    db.notes().upsert(NoteEntity(id, entity.task ?: "Note", entity.notes ?: entity.task.orEmpty(), entity.requestId))
                    linkedId = id
                } else {
                    val extra = entity.notes ?: entity.task.orEmpty()
                    db.notes().upsert(latest.copy(body = "${latest.body}\n$extra".trim()))
                    linkedId = latest.id
                }
            }
            "delete_note" -> {
                val found = db.notes().findByHint(entity.task.orEmpty())
                if (found != null) {
                    db.notes().deleteById(found.id)
                    linkedId = found.id
                } else {
                    errorMsg = "No matching note found."
                }
            }
            "create_calendar_event" -> {
                val writeResult = CalendarExecutor.insertEvent(
                    context = context,
                    title = entity.task ?: "Event",
                    dateIso = entity.date,
                    timeIso = entity.time,
                    durationMinutes = entity.durationMinutes ?: 30,
                    notes = entity.notes,
                    person = entity.person,
                )
                if (writeResult.eventId != null) {
                    val id = "cal_${UUID.randomUUID().toString().take(12)}"
                    db.calendar().upsert(
                        CalendarLinkEntity(
                            id = id,
                            androidEventId = writeResult.eventId,
                            title = entity.task ?: "Event",
                            eventDate = entity.date,
                            eventTime = entity.time,
                            durationMinutes = entity.durationMinutes ?: 30,
                            person = entity.person,
                            sourceRequestId = entity.requestId,
                        )
                    )
                    detailMsg = "Added to ${writeResult.calendarName} (id=${writeResult.eventId})"
                    linkedId = id
                } else {
                    errorMsg = writeResult.error ?: "Could not add event to device Calendar."
                }
            }
            "delete_calendar_event" -> {
                val found = db.calendar().findByHint(entity.task.orEmpty())
                if (found != null) {
                    CalendarExecutor.deleteEvent(context, found.androidEventId)
                    db.calendar().deleteById(found.id)
                    linkedId = found.id
                } else {
                    errorMsg = "No matching calendar event found."
                }
            }
            else -> errorMsg = "Unsupported action."
        }

        val finalStatus = if (linkedId != null && errorMsg == null) "executed" else "failed"
        val updated = entity.copy(
            status = finalStatus,
            linkedItemId = linkedId,
            confirmationReason = errorMsg ?: detailMsg,
        )
        db.actions().upsert(updated)
        logAudit(
            entity.requestId,
            actor,
            toolOf(entity.eventType),
            entity.eventType,
            finalStatus,
            errorMsg ?: detailMsg,
        )
        return updated
    }

    private suspend fun logAudit(
        requestId: String,
        actor: String,
        tool: String,
        action: String,
        outcome: String,
        detail: String?,
    ) {
        db.audit().insert(
            AuditLogEntity(
                id = "aud_${UUID.randomUUID().toString().take(14)}",
                requestId = requestId,
                actor = actor,
                toolName = tool,
                action = action,
                outcome = outcome,
                detail = detail,
            )
        )
    }

    private fun toolOf(eventType: String): String = when {
        eventType.contains("reminder") -> "reminders"
        eventType.contains("task") -> "tasks"
        eventType.contains("note") -> "notes"
        eventType.contains("calendar") -> "calendar"
        else -> "none"
    }
}
