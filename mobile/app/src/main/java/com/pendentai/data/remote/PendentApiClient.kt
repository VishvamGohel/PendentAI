package com.pendentai.data.remote

import com.pendentai.data.local.UserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class PendentApiClient {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun health(settings: UserSettings): Result<HealthResponseDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${settings.backendUrl.trimEnd('/')}/health")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
                    json.decodeFromString<HealthResponseDto>(body)
                }
            }
        }

    suspend fun processVoice(
        settings: UserSettings,
        wavBytes: ByteArray,
        sourceMode: String,
    ): Result<ProcessResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val tz = ZoneId.systemDefault().id
            val nowIso = OffsetDateTime.now().toString()
            val form = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "audio",
                    "clip.wav",
                    wavBytes.toRequestBody("audio/wav".toMediaType()),
                )
                .addFormDataPart("source_mode", sourceMode)
                .addFormDataPart("client_timestamp", nowIso)
                .addFormDataPart("timezone", tz)
                .addFormDataPart("mic_muted", settings.micMuted.toString())
                .build()

            val req = Request.Builder()
                .url("${settings.backendUrl.trimEnd('/')}/v1/voice/process")
                .addHeader("X-Device-Token", settings.deviceToken)
                .post(form)
                .build()

            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
                json.decodeFromString<ProcessResponseDto>(body)
            }
        }
    }

    suspend fun processText(
        settings: UserSettings,
        text: String,
        sourceMode: String,
    ): Result<ProcessResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val dto = TextProcessRequestDto(
                text = text,
                sourceMode = sourceMode,
                clientTimestamp = OffsetDateTime.now().toString(),
                timezone = ZoneId.systemDefault().id,
                permissions = ToolPermissionsDto(
                    remindersAutoExecute = settings.remindersAutoExecute,
                    notesAutoExecute = settings.notesAutoExecute,
                    tasksAutoExecute = settings.tasksAutoExecute,
                    calendarAutoExecute = !settings.calendarAlwaysAsk,
                    micMuted = settings.micMuted,
                ),
            )
            val payload = json.encodeToString(dto)
                .toRequestBody("application/json".toMediaType())

            val req = Request.Builder()
                .url("${settings.backendUrl.trimEnd('/')}/v1/text/process")
                .addHeader("X-Device-Token", settings.deviceToken)
                .post(payload)
                .build()

            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
                json.decodeFromString<ProcessResponseDto>(body)
            }
        }
    }

    suspend fun getSpeakerProfile(settings: UserSettings): Result<SpeakerProfileDto> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${settings.backendUrl.trimEnd('/')}/v1/speaker/profile")
                    .addHeader("X-Device-Token", settings.deviceToken)
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
                    json.decodeFromString<SpeakerProfileDto>(body)
                }
            }
        }

    suspend fun startSpeakerEnrollment(settings: UserSettings): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${settings.backendUrl.trimEnd('/')}/v1/speaker/enroll/start")
                    .addHeader("X-Device-Token", settings.deviceToken)
                    .post("{}".toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                }
            }
        }

    suspend fun uploadEnrollmentSample(
        settings: UserSettings,
        stepIndex: Int,
        wavBytes: ByteArray,
    ): Result<EnrollSampleResponseDto> = withContext(Dispatchers.IO) {
        runCatching {
            val form = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("step_index", stepIndex.toString())
                .addFormDataPart(
                    "audio",
                    "enroll_$stepIndex.wav",
                    wavBytes.toRequestBody("audio/wav".toMediaType()),
                )
                .build()
            val req = Request.Builder()
                .url("${settings.backendUrl.trimEnd('/')}/v1/speaker/enroll/sample")
                .addHeader("X-Device-Token", settings.deviceToken)
                .post(form)
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
                json.decodeFromString<EnrollSampleResponseDto>(body)
            }
        }
    }

    suspend fun deleteSpeakerProfile(settings: UserSettings): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("${settings.backendUrl.trimEnd('/')}/v1/speaker/profile")
                    .addHeader("X-Device-Token", settings.deviceToken)
                    .delete()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                }
            }
        }
}
