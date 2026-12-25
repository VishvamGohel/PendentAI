package com.pendentai.hardware

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.pendentai.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** In-memory event bus pushing voiced ambient segments cleanly to AppViewModel. */
object AmbientEventBus {
    private val _segments = MutableSharedFlow<ByteArray>(extraBufferCapacity = 4)
    val segments = _segments.asSharedFlow()

    private val _running = MutableStateFlow(false)
    val running = _running.asStateFlow()

    private val _muteRequested = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
    val muteRequested = _muteRequested.asSharedFlow()

    internal fun emitSegment(wavBytes: ByteArray) {
        _segments.tryEmit(wavBytes)
    }

    internal fun setRunning(value: Boolean) {
        _running.value = value
    }

    internal fun requestMute() {
        _muteRequested.tryEmit(Unit)
    }
}

/**
 * Step 3 — Privacy-first Ambient Listening Foreground Service.
 * - Keeps a rolling 20-second circular RAM buffer ONLY (0 bytes written to disk).
 * - Local RMS energy/VAD gate filters silence & background chatter.
 * - Displays a persistent notification with a 1-tap Mute button.
 */
class AmbientListeningService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null
    private var recorder: AudioRecord? = null

    @Volatile
    private var active = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP, ACTION_MUTE -> {
                if (intent.action == ACTION_MUTE) AmbientEventBus.requestMute()
                stopCapture()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        startForegroundSafe()
        startCapture()
        return START_STICKY
    }

    private fun startForegroundSafe() {
        ensureChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startCapture() {
        if (active) return
        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)

        val audioRecord = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2,
            )
        }.getOrNull()

        if (audioRecord == null || audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord?.release()
            stopSelf()
            return
        }

        recorder = audioRecord
        active = true
        AmbientEventBus.setRunning(true)
        audioRecord.startRecording()

        loopJob = scope.launch {
            val chunk = ByteArray(minBuf)
            val maxRingBytes = sampleRate * 2 * 20 // 20s RAM-only rolling cap
            val preRollMaxBytes = (sampleRate * 2 * 0.4).toInt() // 0.4s pre-roll keeps first syllable
            val preRoll = ByteArrayOutputStream()
            val segment = ByteArrayOutputStream()

            // Adaptive room noise floor (EMA) so Ambient adapts from quiet bedroom to busy room
            var noiseFloor = 0.008
            var lastEmitMs = 0L
            val cooldownMs = 2_000L

            var inSpeech = false
            var speechStartMs = 0L
            var lastLoudMs = 0L

            while (active) {
                val read = audioRecord.read(chunk, 0, chunk.size)
                if (read <= 0) continue

                val rms = computeRms(chunk, read)
                val now = System.currentTimeMillis()
                val dynamicThreshold = (noiseFloor * 3.0).coerceIn(0.018, 0.09)
                val loud = rms > dynamicThreshold

                if (!inSpeech) {
                    // Track quiet room floor slowly (never let spikes poison baseline)
                    if (rms < dynamicThreshold) {
                        noiseFloor = noiseFloor * 0.96 + rms * 0.04
                    }
                    // Maintain 0.4s rolling pre-roll in RAM so start of "Hey Pendant" isn't clipped
                    appendCapped(preRoll, chunk, read, preRollMaxBytes)

                    if (loud && (now - lastEmitMs) >= cooldownMs) {
                        inSpeech = true
                        speechStartMs = now
                        lastLoudMs = now
                        segment.reset()
                        val leadIn = preRoll.toByteArray()
                        segment.write(leadIn, 0, leadIn.size)
                        appendCapped(segment, chunk, read, maxRingBytes)
                    }
                } else {
                    appendCapped(segment, chunk, read, maxRingBytes)
                    if (loud) lastLoudMs = now

                    val silenceMs = now - lastLoudMs
                    val totalSpeechMs = now - speechStartMs
                    if (silenceMs >= 1_400L || totalSpeechMs >= 15_000L) {
                        val pcm = segment.toByteArray()
                        segment.reset()
                        preRoll.reset()
                        inSpeech = false
                        // Only forward meaningful segments (>= 0.8s voiced audio)
                        if (totalSpeechMs >= 800L && pcm.size >= sampleRate * 2 * 7 / 10) {
                            lastEmitMs = now
                            AmbientEventBus.emitSegment(wrapPcmAsWav(pcm, sampleRate))
                        }
                    }
                }
            }
        }
    }

    private fun appendCapped(out: ByteArrayOutputStream, data: ByteArray, len: Int, maxBytes: Int) {
        if (out.size() + len > maxBytes) {
            val existing = out.toByteArray()
            val keepFrom = (existing.size + len - maxBytes).coerceAtLeast(0)
            out.reset()
            out.write(existing, keepFrom, existing.size - keepFrom)
        }
        out.write(data, 0, len)
    }

    private fun stopCapture() {
        active = false
        AmbientEventBus.setRunning(false)
        loopJob?.cancel()
        loopJob = null
        recorder?.let {
            runCatching { it.stop() }
            it.release()
        }
        recorder = null
    }

    override fun onDestroy() {
        stopCapture()
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "PendentAI Ambient Listening",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Persistent indicator whenever ambient listening is enabled."
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openPi = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val mutePi = PendingIntent.getService(
            this,
            11,
            Intent(this, AmbientListeningService::class.java).apply { action = ACTION_MUTE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("PendentAI Ambient Active")
            .setContentText("Local RAM buffer only · Suggestions require approval")
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_lock_silent_mode, "Mute", mutePi)
            .build()
    }

    private fun computeRms(bytes: ByteArray, length: Int): Double {
        val count = length / 2
        if (count == 0) return 0.0
        var sum = 0.0
        var i = 0
        while (i + 1 < length) {
            val s = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort()
            val v = s / 32768.0
            sum += v * v
            i += 2
        }
        return sqrt(sum / count)
    }

    private fun wrapPcmAsWav(pcm: ByteArray, sampleRateHz: Int): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + pcm.size)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sampleRateHz)
            putInt(sampleRateHz * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(pcm.size)
        }.array()
        return header + pcm
    }

    companion object {
        const val CHANNEL_ID = "pendentai_ambient"
        const val NOTIFICATION_ID = 4041
        const val ACTION_STOP = "com.pendentai.AMBIENT_STOP"
        const val ACTION_MUTE = "com.pendentai.AMBIENT_MUTE"

        fun start(context: Context) {
            val intent = Intent(context, AmbientListeningService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, AmbientListeningService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
