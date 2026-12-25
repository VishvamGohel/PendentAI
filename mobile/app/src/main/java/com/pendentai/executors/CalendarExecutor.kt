package com.pendentai.executors

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.TimeZone

data class DeviceCalendarEvent(
    val eventId: Long,
    val title: String,
    val description: String,
    val dateIso: String,
    val timeIso: String?,
    val startMs: Long,
    val allDay: Boolean,
)

data class CalendarWriteResult(
    val eventId: Long? = null,
    val calendarName: String? = null,
    val error: String? = null,
)

private data class WritableCalendar(
    val id: Long,
    val displayName: String,
    val accountType: String,
    val isPrimary: Boolean,
)

/** Safe wrapper over Android CalendarContract — strictly selects a writable calendar. */
object CalendarExecutor {
    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun listWritableCalendarNames(context: Context): List<String> {
        if (!hasPermission(context)) return emptyList()
        return queryWritableCalendars(context).map { "${it.displayName} (${it.accountType})" }
    }

    fun insertEvent(
        context: Context,
        title: String,
        dateIso: String?,
        timeIso: String?,
        durationMinutes: Int,
        notes: String?,
        person: String? = null,
    ): CalendarWriteResult {
        if (!hasPermission(context)) {
            return CalendarWriteResult(error = "Calendar permission not granted.")
        }
        if (dateIso.isNullOrBlank() || timeIso.isNullOrBlank()) {
            return CalendarWriteResult(error = "Event date or time is missing.")
        }

        val startMs = runCatching {
            val ldt = LocalDateTime.of(LocalDate.parse(dateIso), LocalTime.parse(timeIso))
            ldt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrElse {
            return CalendarWriteResult(error = "Invalid date/time format ($dateIso $timeIso).")
        }

        val target = selectBestWritableCalendar(context)
            ?: return CalendarWriteResult(error = "No writable calendar found on this device.")

        val desc = buildString {
            if (!person.isNullOrBlank()) append("With: $person\n")
            if (!notes.isNullOrBlank()) append(notes)
        }.trim()

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, target.id)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DESCRIPTION, desc)
            put(CalendarContract.Events.DTSTART, startMs)
            put(CalendarContract.Events.DTEND, startMs + durationMinutes * 60_000L)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            put(CalendarContract.Events.HAS_ALARM, 1)
        }

        return runCatching {
            val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            val eventId = uri?.lastPathSegment?.toLongOrNull()
                ?: return CalendarWriteResult(error = "Calendar app rejected the insert.")

            // Attach a default 10-minute system reminder inside the real calendar event
            runCatching {
                val remValues = ContentValues().apply {
                    put(CalendarContract.Reminders.EVENT_ID, eventId)
                    put(CalendarContract.Reminders.MINUTES, 10)
                    put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                }
                context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, remValues)
            }

            CalendarWriteResult(eventId = eventId, calendarName = target.displayName)
        }.getOrElse { err ->
            CalendarWriteResult(error = "Calendar write failed: ${err.message}")
        }
    }

    fun deleteEvent(context: Context, eventId: Long?) {
        if (eventId == null || !hasPermission(context)) return
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    /**
     * Read-only query over Android CalendarContract.Instances — includes BOTH single
     * and recurring events across Samsung Calendar & Google Calendar!
     */
    fun listEvents(
        context: Context,
        startDate: LocalDate = LocalDate.now(),
        endDate: LocalDate = startDate.plusDays(14),
    ): List<DeviceCalendarEvent> {
        if (!hasPermission(context)) return emptyList()
        val zone = ZoneId.systemDefault()
        val beginMs = startDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = endDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, beginMs)
        ContentUris.appendId(uriBuilder, endMs)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.ALL_DAY,
        )

        val events = mutableListOf<DeviceCalendarEvent>()
        runCatching {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val eventId = cursor.getLong(0)
                    val title = cursor.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                    val desc = cursor.getString(2).orEmpty()
                    val begin = cursor.getLong(3)
                    val allDay = cursor.getInt(4) == 1
                    val ldt = Instant.ofEpochMilli(begin).atZone(zone).toLocalDateTime()
                    events.add(
                        DeviceCalendarEvent(
                            eventId = eventId,
                            title = title,
                            description = desc,
                            dateIso = ldt.toLocalDate().toString(),
                            timeIso = if (allDay) null else "%02d:%02d".format(ldt.hour, ldt.minute),
                            startMs = begin,
                            allDay = allDay,
                        )
                    )
                }
            }
        }
        return events
    }

    fun openEvent(context: Context, eventId: Long?) {
        val intent = if (eventId != null) {
            Intent(Intent.ACTION_VIEW).apply {
                data = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Intent.ACTION_VIEW).apply {
                data = CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build()
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        runCatching { context.startActivity(intent) }
    }

    private fun selectBestWritableCalendar(context: Context): WritableCalendar? {
        val writable = queryWritableCalendars(context)
        if (writable.isEmpty()) return null
        return writable.firstOrNull { it.isPrimary && it.accountType.contains("google", true) }
            ?: writable.firstOrNull { it.isPrimary }
            ?: writable.firstOrNull { it.accountType.contains("google", true) }
            ?: writable.firstOrNull { it.accountType.contains("samsung", true) }
            ?: writable.firstOrNull()
    }

    private fun queryWritableCalendars(context: Context): List<WritableCalendar> {
        val out = mutableListOf<WritableCalendar>()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
        )
        val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
        val selectionArgs = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())

        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                out.add(
                    WritableCalendar(
                        id = cursor.getLong(0),
                        displayName = cursor.getString(1) ?: "Calendar",
                        accountType = cursor.getString(2) ?: "local",
                        isPrimary = cursor.getInt(3) == 1,
                    )
                )
            }
        }
        return out
    }
}
