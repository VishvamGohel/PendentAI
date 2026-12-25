package com.pendentai.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ToolPermissionsDto(
    @SerialName("reminders_enabled") val remindersEnabled: Boolean = true,
    @SerialName("reminders_auto_execute") val remindersAutoExecute: Boolean = true,
    @SerialName("notes_enabled") val notesEnabled: Boolean = true,
    @SerialName("notes_auto_execute") val notesAutoExecute: Boolean = true,
    @SerialName("tasks_enabled") val tasksEnabled: Boolean = true,
    @SerialName("tasks_auto_execute") val tasksAutoExecute: Boolean = true,
    @SerialName("calendar_enabled") val calendarEnabled: Boolean = true,
    @SerialName("calendar_auto_execute") val calendarAutoExecute: Boolean = false,
    @SerialName("mic_muted") val micMuted: Boolean = false,
)

@Serializable
data class TextProcessRequestDto(
    val text: String,
    @SerialName("source_mode") val sourceMode: String = "direct_button",
    @SerialName("client_timestamp") val clientTimestamp: String,
    val timezone: String,
    val permissions: ToolPermissionsDto = ToolPermissionsDto(),
)

@Serializable
data class ActionRequestDto(
    @SerialName("request_id") val requestId: String,
    @SerialName("idempotency_key") val idempotencyKey: String,
    @SerialName("event_type") val eventType: String,
    @SerialName("source_mode") val sourceMode: String,
    @SerialName("intent_category") val intentCategory: String,
    val task: String? = null,
    val person: String? = null,
    val date: String? = null,
    val time: String? = null,
    val timezone: String = "Asia/Kolkata",
    @SerialName("duration_minutes") val durationMinutes: Int? = null,
    val notes: String? = null,
    val priority: String = "normal",
    val confidence: Float = 0f,
    @SerialName("risk_level") val riskLevel: String = "low",
    @SerialName("requires_confirmation") val requiresConfirmation: Boolean = true,
    @SerialName("confirmation_reason") val confirmationReason: String? = null,
    val status: String = "pending",
    @SerialName("is_duplicate") val isDuplicate: Boolean = false,
)

@Serializable
data class VoiceStageTimingsDto(
    @SerialName("decode_ms") val decodeMs: Int = 0,
    @SerialName("vad_ms") val vadMs: Int = 0,
    @SerialName("stt_ms") val sttMs: Int = 0,
    @SerialName("llm_ms") val llmMs: Int = 0,
    @SerialName("total_ms") val totalMs: Int = 0,
    @SerialName("detected_language") val detectedLanguage: String? = null,
    @SerialName("stt_model") val sttModel: String? = null,
    @SerialName("is_silence") val isSilence: Boolean = false,
)

@Serializable
data class SearchFilterDto(
    @SerialName("raw_query") val rawQuery: String = "",
    @SerialName("detected_language") val detectedLanguage: String? = null,
    @SerialName("query_type") val queryType: String = "lookup",
    @SerialName("target_types") val targetTypes: List<String> = emptyList(),
    @SerialName("status_filter") val statusFilter: String = "open",
    @SerialName("priority_filter") val priorityFilter: String = "any",
    @SerialName("time_scope") val timeScope: String = "all",
    val date: String? = null,
    @SerialName("date_start") val dateStart: String? = null,
    @SerialName("date_end") val dateEnd: String? = null,
    @SerialName("time_of_day") val timeOfDay: String = "any",
    val time: String? = null,
    val person: String? = null,
    val keywords: List<String> = emptyList(),
    @SerialName("exclude_keywords") val excludeKeywords: List<String> = emptyList(),
    @SerialName("sort_by") val sortBy: String = "relevance",
    @SerialName("prefer_latest") val preferLatest: Boolean = false,
    @SerialName("is_briefing") val isBriefing: Boolean = false,
    val limit: Int = 8,
    @SerialName("empty_reply_hint") val emptyReplyHint: String? = null,
)

@Serializable
data class ProcessResponseDto(
    @SerialName("request_id") val requestId: String,
    val transcript: String,
    @SerialName("intent_category") val intentCategory: String,
    @SerialName("llm_provider") val llmProvider: String,
    @SerialName("latency_ms") val latencyMs: Int,
    val action: ActionRequestDto,
    val actions: List<ActionRequestDto> = emptyList(),
    @SerialName("voice_timings") val voiceTimings: VoiceStageTimingsDto? = null,
    @SerialName("wake_detected") val wakeDetected: Boolean = false,
    @SerialName("speaker_confidence") val speakerConfidence: Float? = null,
    @SerialName("speaker_verified") val speakerVerified: Boolean? = null,
    @SerialName("search_query") val searchQuery: String? = null,
    @SerialName("search_filter") val searchFilter: SearchFilterDto? = null,
    @SerialName("reply_text") val replyText: String? = null,
    @SerialName("follow_up_question") val followUpQuestion: String? = null,
    val message: String,
)

@Serializable
data class EnrollmentPromptDto(
    val step: Int,
    val text: String,
)

@Serializable
data class SpeakerProfileDto(
    val enrolled: Boolean = false,
    @SerialName("samples_count") val samplesCount: Int = 0,
    val threshold: Float = 0.70f,
    @SerialName("updated_at") val updatedAt: String? = null,
    val prompts: List<EnrollmentPromptDto> = emptyList(),
)

@Serializable
data class EnrollSampleResponseDto(
    val accepted: Boolean = false,
    val step: Int? = null,
    val collected: Int = 0,
    @SerialName("total_steps") val totalSteps: Int = 4,
    val completed: Boolean = false,
    val threshold: Float? = null,
    val message: String? = null,
    val error: String? = null,
)

@Serializable
data class HealthResponseDto(
    val status: String,
    val version: String,
    val providers: List<String> = emptyList(),
    @SerialName("voice_pipeline") val voicePipeline: String = "",
    @SerialName("whisper_model") val whisperModel: String? = null,
    @SerialName("speaker_enrolled") val speakerEnrolled: Boolean = false,
)
