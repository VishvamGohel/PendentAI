package com.pendentai

import android.app.Application
import com.pendentai.executors.ReminderNotificationScheduler

class PendentApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ReminderNotificationScheduler.ensureChannel(this)
    }
}
