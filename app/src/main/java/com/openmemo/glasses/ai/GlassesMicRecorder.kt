package com.openmemo.glasses.ai

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Records one spoken command from the current communication device (the glasses' SCO mic once routed)
 * and stops on its own after a pause that follows speech.
 */
object GlassesMicRecorder {
    const val SAMPLE_RATE = 16_000

    /**
     * Blocking; returns 16 kHz mono PCM16, or an empty array when nothing could be recorded.
     * [onLive] runs once the mic really delivers sound: the glasses' SCO mic sends exact zeros for about a
     * second after the link opens, and words spoken then are lost. Those frames are dropped, and the turn's
     * "Listening…" waits for [onLive]. If the mic stays silent for [MAX_WAIT_FOR_LIVE_MS], recording goes on anyway.
     */
    @SuppressLint("MissingPermission") // RECORD_AUDIO is granted before any voice turn starts
    fun recordUtterance(cancelled: AtomicBoolean, onLive: () -> Unit = {}): ByteArray {
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 4)
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return ByteArray(0)
        }
        val out = ByteArrayOutputStream()
        val detector = EndOfSpeechDetector()
        val frame = ByteArray(FRAME_BYTES)
        rec.startRecording()
        var live = false
        var waitedMs = 0
        try {
            while (!cancelled.get()) {
                val n = rec.read(frame, 0, frame.size)
                if (n <= 0) break
                if (!live) {
                    if (isDigitalSilence(frame, n) && waitedMs < MAX_WAIT_FOR_LIVE_MS) {
                        waitedMs += FRAME_MS
                        continue
                    }
                    live = true
                    onLive()
                }
                out.write(frame, 0, n)
                if (detector.onFrame(rms(frame, n))) break
            }
        } finally {
            rec.stop()
            rec.release()
        }
        return out.toByteArray()
    }

    /** Wraps PCM16 mono in a WAV header. */
    fun toWav(pcm: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(SAMPLE_RATE); putInt(SAMPLE_RATE * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(pcm.size)
        }
        return header.array() + pcm
    }

    /** True when every sample is exactly zero: no sound reaches the app yet, not even the mic's own noise. */
    fun isDigitalSilence(frame: ByteArray, length: Int): Boolean {
        for (i in 0 until length) if (frame[i].toInt() != 0) return false
        return true
    }

    fun rms(frame: ByteArray, length: Int): Double {
        var sum = 0.0
        var i = 0
        while (i + 1 < length) {
            val sample = (frame[i].toInt() and 0xFF) or (frame[i + 1].toInt() shl 8)
            sum += sample.toDouble() * sample
            i += 2
        }
        return sqrt(sum / (length / 2).coerceAtLeast(1))
    }

    private const val FRAME_MS = 20
    private const val FRAME_BYTES = SAMPLE_RATE * 2 / 50 // 20 ms
    const val MAX_WAIT_FOR_LIVE_MS = 3_000
}

/**
 * Decides when a spoken command is over, one 20 ms frame at a time: after [silenceAfterSpeechMs] of quiet
 * that follows speech, after [noSpeechMs] with no speech at all, or at [maxMs].
 */
class EndOfSpeechDetector(
    /**
     * Speech through the glasses mic measures RMS 100–1000 (mostly 200–600) and their silence about 1, so 700
     * took the softer half of a sentence for a pause and stopped mid-question.
     */
    private val speechRms: Double = 150.0,
    private val silenceAfterSpeechMs: Int = 1_200,
    private val noSpeechMs: Int = 5_000,
    private val maxMs: Int = 10_000,
    private val frameMs: Int = 20
) {
    private var elapsed = 0
    private var heardSpeech = false
    private var quietFor = 0

    /** Returns true when recording should stop. */
    fun onFrame(rms: Double): Boolean {
        elapsed += frameMs
        if (rms >= speechRms) {
            heardSpeech = true
            quietFor = 0
        } else {
            quietFor += frameMs
        }
        return elapsed >= maxMs ||
            (heardSpeech && quietFor >= silenceAfterSpeechMs) ||
            (!heardSpeech && elapsed >= noSpeechMs)
    }
}
