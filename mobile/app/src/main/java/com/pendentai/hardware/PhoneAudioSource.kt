package com.pendentai.hardware

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * M1/M2 AudioSource backed by Android AudioRecord (16 kHz mono 16-bit PCM).
 * Audio stays strictly in RAM and is discarded immediately after encoding/upload —
 * zero raw audio files are ever written to device storage.
 */
class PhoneAudioSource : AudioSource {
    private val sampleRate = 16_000
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val encoding = AudioFormat.ENCODING_PCM_16BIT
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    override var isCapturing: Boolean = false
        private set

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    private var recorder: AudioRecord? = null
    private var captureJob: Job? = null
    private var pcmBuffer = ByteArrayOutputStream()

    @SuppressLint("MissingPermission")
    override suspend fun startRecording(silenceWaitMs: Long, onAutoStop: () -> Unit) {
        if (isCapturing) return
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, encoding)
            .coerceAtLeast(4096)

        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            channelConfig,
            encoding,
            minBuf * 2,
        )
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            throw IllegalStateException("Microphone failed to initialize.")
        }

        pcmBuffer = ByteArrayOutputStream()
        recorder = audioRecord
        isCapturing = true
        audioRecord.startRecording()

        captureJob = scope.launch {
            val chunk = ByteArray(minBuf)
            val startedMs = System.currentTimeMillis()
            var lastSpeechMs = startedMs
            var heardSpeech = false

            while (isCapturing) {
                val read = audioRecord.read(chunk, 0, chunk.size)
                if (read > 0) {
                    synchronized(pcmBuffer) {
                        pcmBuffer.write(chunk, 0, read)
                    }
                    val rms = computeRmsPcm16(chunk, read)
                    _micLevel.value = (rms.toFloat() * 7.5f).coerceIn(0f, 1f)
                    val now = System.currentTimeMillis()
                    if (rms > 0.022) {
                        heardSpeech = true
                        lastSpeechMs = now
                    }
                    val quietFor = now - lastSpeechMs
                    val totalFor = now - startedMs
                    if ((heardSpeech && quietFor >= silenceWaitMs) || (!heardSpeech && totalFor >= 10_000L)) {
                        isCapturing = false
                        onAutoStop()
                        break
                    }
                }
            }
        }
    }

    override suspend fun stopAndEncodeWav(): ByteArray? {
        isCapturing = false
        _micLevel.value = 0f
        captureJob?.join()
        captureJob = null

        recorder?.let {
            runCatching { it.stop() }
            it.release()
        }
        recorder = null

        val rawPcm = synchronized(pcmBuffer) {
            val bytes = pcmBuffer.toByteArray()
            pcmBuffer.reset()
            bytes
        }
        if (rawPcm.isEmpty()) return null
        return wrapPcmAsWav(rawPcm, sampleRate)
    }

    override fun cancel() {
        isCapturing = false
        _micLevel.value = 0f
        captureJob?.cancel()
        captureJob = null
        recorder?.let {
            runCatching { it.stop() }
            it.release()
        }
        recorder = null
        synchronized(pcmBuffer) { pcmBuffer.reset() }
    }

    private fun computeRmsPcm16(bytes: ByteArray, length: Int): Double {
        val sampleCount = length / 2
        if (sampleCount == 0) return 0.0
        var sumSq = 0.0
        var i = 0
        while (i + 1 < length) {
            val sample = ((bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xFF)).toShort()
            val normalized = sample / 32768.0
            sumSq += normalized * normalized
            i += 2
        }
        return sqrt(sumSq / sampleCount)
    }

    private fun wrapPcmAsWav(pcm: ByteArray, sampleRateHz: Int): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + pcm.size)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1) // PCM
            putShort(1) // mono
            putInt(sampleRateHz)
            putInt(sampleRateHz * 2) // byte rate
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray())
            putInt(pcm.size)
        }.array()
        return header + pcm
    }
}
