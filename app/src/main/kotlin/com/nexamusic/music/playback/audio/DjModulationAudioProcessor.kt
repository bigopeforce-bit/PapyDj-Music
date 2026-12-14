package com.nexamusic.music.playback.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Per-deck live DJ modulation DSP supporting stereo Flanger sweep and Lo-Fi Bitcrusher.
 */
@UnstableApi
class DjModulationAudioProcessor : BaseAudioProcessor() {

    @Volatile var flangerMix: Float = 0f
    @Volatile var bitcrushAmount: Float = 0f

    private var sampleRate = 44100
    private var channels = 2
    private var delayBuf = FloatArray(2048 * 2)
    private var writePos = 0
    private var lfoPhase = 0.0
    private var crushCounter = 0
    private var heldL = 0f
    private var heldR = 0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT ||
            inputAudioFormat.sampleRate <= 0 ||
            inputAudioFormat.channelCount !in 1..2
        ) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        val maxDelay = (sampleRate * 0.02f).toInt().coerceAtLeast(512)
        delayBuf = FloatArray(maxDelay * channels)
        writePos = 0
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val fMix = flangerMix.coerceIn(0f, 1f)
        val bAmt = bitcrushAmount.coerceIn(0f, 1f)

        val out = replaceOutputBuffer(remaining)
        if (fMix < 0.01f && bAmt < 0.01f) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val inOrder = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        out.order(ByteOrder.LITTLE_ENDIAN)
        val bufFrames = delayBuf.size / channels
        val lfoInc = (2.0 * PI * 0.45) / sampleRate
        val stepHold = 1 + (bAmt * 14f).toInt()
        val levels = (16384f * (1f - bAmt * 0.94f)).coerceAtLeast(8f)

        val frameCount = remaining / (2 * channels)
        for (f in 0 until frameCount) {
            var sL = inOrder.short / 32768f
            var sR = if (channels == 2) inOrder.short / 32768f else sL

            if (fMix >= 0.01f && bufFrames > 64) {
                val modFrames = (0.0012 + 0.0028 * (0.5 + 0.5 * sin(lfoPhase))) * sampleRate
                lfoPhase += lfoInc
                if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI

                val rPos = (writePos - modFrames.toInt() + bufFrames) % bufFrames
                val dL = delayBuf[rPos * channels]
                val dR = if (channels == 2) delayBuf[rPos * channels + 1] else dL

                delayBuf[writePos * channels] = sL + dL * 0.35f
                if (channels == 2) delayBuf[writePos * channels + 1] = sR + dR * 0.35f
                writePos = (writePos + 1) % bufFrames

                sL = sL * (1f - fMix * 0.5f) + dL * fMix * 0.65f
                sR = sR * (1f - fMix * 0.5f) + dR * fMix * 0.65f
            }

            if (bAmt >= 0.01f) {
                if (crushCounter % stepHold == 0) {
                    heldL = (sL * levels).roundToInt() / levels
                    heldR = (sR * levels).roundToInt() / levels
                }
                crushCounter++
                sL = sL * (1f - bAmt) + heldL * bAmt
                sR = sR * (1f - bAmt) + heldR * bAmt
            }

            out.putShort((sL * 32767f).roundToInt().coerceIn(-32767, 32767).toShort())
            if (channels == 2) {
                out.putShort((sR * 32767f).roundToInt().coerceIn(-32767, 32767).toShort())
            }
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }
}
