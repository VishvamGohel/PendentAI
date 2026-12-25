package com.pendentai.executors

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.pendentai.data.local.PendentDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object ReminderNotificationScheduler {
    const val CHANNEL_ID = "pendentai_reminders"
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_ID = "extra_id"
    const val ACTION_DONE = "com.pendentai.ACTION_REMINDER_DONE"
    const val ACTION_SNOOZE = "com.pendentai.ACTION_REMINDER_SNOOZE"

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "PendentAI Reminders",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Scheduled voice reminders from PendentAI"
            enableVibration(true)
        }
        nm.createNotificationChannel(channel)
    }

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    fun schedule(
        context: Context,
        reminderId: String,
        title: String,
        dueDate: String?,
        dueTime: String?,
    ): String {
        if (dueDate.isNullOrBlank() || dueTime.isNullOrBlank()) return "Saved (no time set)"
        val triggerMs = runCatching {
            val d = LocalDate.parse(dueDate)
            val t = LocalTime.parse(dueTime)
            LocalDateTime.of(d, t).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull() ?: return "Saved (invalid time)"

        if (triggerMs <= System.currentTimeMillis()) return "Saved (time already passed)"
        return scheduleAt(context, reminderId, title, triggerMs)
    }

    fun scheduleAt(
        context: Context,
        reminderId: String,
        title: String,
        triggerMs: Long,
    ): String {
        ensureChannel(context)
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(EXTRA_ID, reminderId)
            putExtra(EXTRA_TITLE, title)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            reminderId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return runCatching {
            if (canScheduleExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
                "Exact alarm scheduled"
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
                "Scheduled (allow Exact Alarms for precision)"
            }
        }.getOrElse { err ->
            "Alarm failed: ${err.message}"
        }
    }

    fun scheduleTestAlert(context: Context, delaySeconds: Int = 5): String =
        scheduleAt(
            context = context,
            reminderId = "test_${System.currentTimeMillis()}",
            title = "Test reminder from PendentAI — alerts are working!",
            triggerMs = System.currentTimeMillis() + delaySeconds * 1000L,
        )

    fun cancel(context: Context, reminderId: String) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            reminderId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pi)
    }

    /** Opens the phone's Clock app pre-filled with a real ringing alarm. */
    fun openClockAlarm(context: Context, title: String, dueTime: String?) {
        val parsed = dueTime?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_MESSAGE, title)
            if (parsed != null) {
                putExtra(AlarmClock.EXTRA_HOUR, parsed.hour)
                putExtra(AlarmClock.EXTRA_MINUTES, parsed.minute)
            }
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReminderNotificationScheduler.ensureChannel(context)
        val id = intent.getStringExtra(ReminderNotificationScheduler.EXTRA_ID) ?: return
        val title = intent.getStringExtra(ReminderNotificationScheduler.EXTRA_TITLE) ?: "Reminder"

        val doneIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            action = ReminderNotificationScheduler.ACTION_DONE
            putExtra(ReminderNotificationScheduler.EXTRA_ID, id)
            putExtra(ReminderNotificationScheduler.EXTRA_TITLE, title)
        }
        val donePi = PendingIntent.getBroadcast(
            context,
            id.hashCode() + 1,
            doneIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snoozeIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            action = ReminderNotificationScheduler.ACTION_SNOOZE
            putExtra(ReminderNotificationScheduler.EXTRA_ID, id)
            putExtra(ReminderNotificationScheduler.EXTRA_TITLE, title)
        }
        val snoozePi = PendingIntent.getBroadcast(
            context,
            id.hashCode() + 2,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, ReminderNotificationScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("PendentAI")
            .setContentText(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_menu_save, "Done", donePi)
            .addAction(android.R.drawable.ic_menu_recent_history, "Snooze 15m", snoozePi)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(id.hashCode(), notification)
    }
}

class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(ReminderNotificationScheduler.EXTRA_ID) ?: return
        val title = intent.getStringExtra(ReminderNotificationScheduler.EXTRA_TITLE) ?: "Reminder"
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(id.hashCode())

        when (intent.action) {
            ReminderNotificationScheduler.ACTION_DONE -> {
                if (!id.startsWith("test_")) {
                    val pending = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        runCatching {
                            PendentDatabase.get(context).reminders().setStatus(id, "done")
                        }
                        pending.finish()
                    }
                }
            }
            ReminderNotificationScheduler.ACTION_SNOOZE -> {
                ReminderNotificationScheduler.scheduleAt(
                    context = context,
                    reminderId = id,
                    title = title,
                    triggerMs = System.currentTimeMillis() + 15 * 60_000L,
                )
            }
        }
    }
}
