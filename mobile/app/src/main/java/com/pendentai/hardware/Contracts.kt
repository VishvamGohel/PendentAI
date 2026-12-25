package com.pendentai.hardware

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Hardware-agnostic contracts decoupling PendentAI from the physical pendant.
 * M1/M2 plug in Phone implementations; M3 plugs in BLE Pendant implementations
 * with zero changes to the AI agent or screens.
 */

enum class AgentVisualState {
    IDLE,
    AMBIENT,
    LISTENING,
    THINKING,
    CONFIRM,
    SUCCESS,
    MUTED,
    ERROR,
}

sealed interface TriggerEvent {
    val timestampMs: Long
    data class PushToTalkStart(override val timestampMs: Long) : TriggerEvent
    data class PushToTalkStop(override val timestampMs: Long) : TriggerEvent
    data class WakePhraseDetected(override val timestampMs: Long, val confidence: Float) : TriggerEvent
    data class MuteToggled(override val timestampMs: Long, val muted: Boolean) : TriggerEvent
}

data class DeviceHealthSnapshot(
    val connected: Boolean,
    val sourceLabel: String,
    val batteryPercent: Int? = null,
    val isCharging: Boolean = false,
    val rssiDbm: Int? = null,
    val micPermissionGranted: Boolean = false,
    val muted: Boolean = false,
)

interface AudioSource {
    val isCapturing: Boolean
    suspend fun startRecording(silenceWaitMs: Long, onAutoStop: () -> Unit)
    suspend fun stopAndEncodeWav(): ByteArray?
    fun cancel()
}

interface TriggerSource {
    fun events(): Flow<TriggerEvent>
}

interface StatusIndicator {
    val visualState: StateFlow<AgentVisualState>
    fun setState(state: AgentVisualState)
}

interface DeviceHealth {
    val snapshot: StateFlow<DeviceHealthSnapshot>
}
