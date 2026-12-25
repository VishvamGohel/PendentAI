package com.pendentai.data.local

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class UserSettings(
    val backendUrl: String = "http://10.0.2.2:8000", // Emulator loopback to dev PC
    val deviceToken: String = "",
    val ambientEnabled: Boolean = false,
    val micMuted: Boolean = false,
    val silenceWaitMs: Long = 1800L,
    val remindersAutoExecute: Boolean = true,
    val notesAutoExecute: Boolean = true,
    val tasksAutoExecute: Boolean = true,
    val calendarAlwaysAsk: Boolean = true,
    val cloudSyncEnabled: Boolean = false, // Disabled by default (local-first)
)

/** Keystore-backed encrypted preferences — never stores LLM API keys on the device. */
class PreferencesStore(context: Context) {
    private val prefs by lazy {
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context.applicationContext,
            "pendentai_user_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<UserSettings> = _state.asStateFlow()

    private fun load(): UserSettings = UserSettings(
        backendUrl = prefs.getString("backend_url", "http://10.0.2.2:8000") ?: "http://10.0.2.2:8000",
        deviceToken = prefs.getString("device_token", "") ?: "",
        ambientEnabled = prefs.getBoolean("ambient_enabled", false),
        micMuted = prefs.getBoolean("mic_muted", false),
        silenceWaitMs = prefs.getLong("silence_wait_ms", 1800L),
        remindersAutoExecute = prefs.getBoolean("reminders_auto", true),
        notesAutoExecute = prefs.getBoolean("notes_auto", true),
        tasksAutoExecute = prefs.getBoolean("tasks_auto", true),
        calendarAlwaysAsk = prefs.getBoolean("calendar_ask", true),
        cloudSyncEnabled = prefs.getBoolean("cloud_sync", false),
    )

    fun update(transform: (UserSettings) -> UserSettings) {
        val next = transform(_state.value)
        prefs.edit()
            .putString("backend_url", next.backendUrl.trimEnd('/'))
            .putString("device_token", next.deviceToken.trim())
            .putBoolean("ambient_enabled", next.ambientEnabled)
            .putBoolean("mic_muted", next.micMuted)
            .putLong("silence_wait_ms", next.silenceWaitMs)
            .putBoolean("reminders_auto", next.remindersAutoExecute)
            .putBoolean("notes_auto", next.notesAutoExecute)
            .putBoolean("tasks_auto", next.tasksAutoExecute)
            .putBoolean("calendar_ask", next.calendarAlwaysAsk)
            .putBoolean("cloud_sync", next.cloudSyncEnabled)
            .apply()
        _state.value = next
    }
}
