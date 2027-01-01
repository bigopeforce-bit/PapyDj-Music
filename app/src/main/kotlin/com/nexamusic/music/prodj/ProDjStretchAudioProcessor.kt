package com.nexamusic.music.prodj

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Media3 AudioProcessor wrapper for the native Rubber Band real-time stretcher.
 *
 * Active only when the native backend is loaded and a key-locked tempo ratio inside
 * [ProDjTempoPolicy] is requested; otherwise it is a byte-exact pass-through.
 * Never runs the stretcher on an Oboe callback; Media3's audio sink worker owns it.
 */
@UnstableApi
class ProDjStretchAudioProcessor : BaseAudioProcessor() {
    @Volatile
    var timeRatio: Double = 1.0
        set(value) {
            val clamped = value.coerceIn(0.5, 2.0)
            field = clamped
            applyRatio()
        }

    @Volatile
    var keyLock: Boolean = true

    private var channels = 0
    private var sampleRate = 0
    private var handle = 0L
    private var appliedRatio = 1.0
    private var stretchActive = false
    private var floatScratch = FloatArray(0)

    private fun nativeAvailable(): Boolean =
        runCatching { ProDjNative.status().rubberBand }.getOrDefault(false)

    /**
     * [timeRatio] follows Rubber Band's convention: stretched duration / original duration,
     * so a tempo speed of 1.08 corresponds to a time ratio of 1 / 1.08.
     */
    private fun desiredRatio(): Double? {
        if (!keyLock) return null
        val speed = 1.0 / timeRatio
        return ProDjTempoPolicy.allowedRatio(1.0, speed, 0.9)
            ?.let { 1.0 / it }
            ?.takeIf { it != 1.0 }
    }

    @Synchronized
    private fun applyRatio() {
        val ratio = desiredRatio()
        if (ratio == null) {
            if (handle != 0L) {
                ProDjNative.destroyStretcher(handle)
                handle = 0L
            }
            stretchActive = false
            appliedRatio = 1.0
            return
        }
        if (channels <= 0 || sampleRate <= 0 || !nativeAvailable()) return
        if (handle == 0L) {
            handle = ProDjNative.createStretcher(PcmFormat(sampleRate, channels), ratio, 1.0)
            stretchActive = handle != 0L
            appliedRatio = if (stretchActive) ratio else 1.0
        } else if (ratio != appliedRatio) {
            stretchActive = ProDjNative.setStretcherRatio(handle, ratio, 1.0)
            if (stretchActive) appliedRatio = ratio
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT ||
            inputAudioFormat.channelCount !in 1..2 ||
            inputAudioFormat.sampleRate <= 0
        ) return AudioProcessor.AudioFormat.NOT_SET
        destroyHandle()
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        applyRatio()
        return inputAudioFormat
    }

    @Synchronized
    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0 || channels == 0 || !stretchActive || handle == 0L) {
            if (remaining > 0) {
                val output = replaceOutputBuffer(remaining)
                output.put(inputBuffer)
                output.flip()
            }
            return
        }
        inputBuffer.order(ByteOrder.nativeOrder())
        val frames = remaining / (channels * 2)
        val floats = FloatArray(frames * channels)
        val base = inputBuffer.position()
        for (i in floats.indices) {
            floats[i] = inputBuffer.getShort(base + i * 2).toFloat() / 32768f
        }
        inputBuffer.position(base + frames * channels * 2)

        val out = runCatching { ProDjNative.processStretcher(handle, floats, false) }.getOrNull()
        if (out == null || out.isEmpty()) return
        val pcm = floatsToPcm16(out)
        val output = replaceOutputBuffer(pcm.remaining())
        output.put(pcm)
        output.flip()
    }

    @Synchronized
    override fun onQueueEndOfStream() {
        val h = handle
        if (h == 0L || !stretchActive || channels == 0) return
        val drain = floatScratch.takeIf { it.size == channels * 1024 } ?: FloatArray(channels * 1024)
        val out = runCatching { ProDjNative.processStretcher(h, drain, true) }.getOrNull()
        if (out == null || out.isEmpty()) return
        val pcm = floatsToPcm16(out)
        val output = replaceOutputBuffer(pcm.remaining())
        output.put(pcm)
        output.flip()
    }

    override fun onFlush() {
        destroyHandle()
        applyRatio()
    }

    override fun onReset() {
        destroyHandle()
        channels = 0
        sampleRate = 0
        timeRatio = 1.0
        keyLock = true
    }

    @Synchronized
    private fun destroyHandle() {
        if (handle != 0L) {
            ProDjNative.destroyStretcher(handle)
            handle = 0L
        }
        stretchActive = false
        appliedRatio = 1.0
    }

    private fun floatsToPcm16(floats: FloatArray): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(floats.size * 2).order(ByteOrder.nativeOrder())
        for (v in floats) {
            val sample = (v.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
            buf.putShort(sample)
        }
        buf.flip()
        return buf
    }
}
