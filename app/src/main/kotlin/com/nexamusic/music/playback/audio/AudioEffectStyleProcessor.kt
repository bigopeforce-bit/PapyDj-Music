package com.nexamusic.music.playback.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

enum class AudioEffectStyle(
    val id: String,
    val title: String,
    val subtitle: String,
    val speed: Float = 1f,
    val pitch: Float = 1f,
) {
    NONE("NONE", "Normal", "Original studio sound"),
    EIGHT_D("EIGHT_D", "8D Audio", "360° rotating binaural surround"),
    SLOWED_REVERB("SLOWED_REVERB", "Slowed + Reverb", "0.85× dreamy tempo & lush hall reverb", 0.85f, 0.85f),
    RADIO("RADIO", "Radio Style", "Vintage FM 300Hz–3.4kHz broadcast"),
    BASS_BOOST("BASS_BOOST", "Bass Boost", "Deep sub-bass punch & club warmth"),
    LOFI_VINYL("LOFI_VINYL", "Lo-Fi Vinyl", "Warm tape roll-off & vinyl crackle"),
    CONCERT_HALL("CONCERT_HALL", "Concert Hall", "Wide arena reflections & depth"),
    NIGHTCORE("NIGHTCORE", "Nightcore", "1.20× sped-up energy & crisp highs", 1.20f, 1.20f),
    VAPORWAVE("VAPORWAVE", "Vaporwave", "0.80× retro tape chorus & haze", 0.80f, 0.80f),
    SURROUND_3D("SURROUND_3D", "3D Surround", "Ultra-wide stereo stage & room air"),
    UNDERWATER("UNDERWATER", "Underwater", "Deep 450Hz submerged low-pass wash"),
    PHONE_CALL("PHONE_CALL", "Phone Call", "Retro 500Hz–2.4kHz lo-fi telephone");

    companion object {
        fun fromId(id: String?): AudioEffectStyle =
            entries.firstOrNull { it.id == id } ?: NONE
    }
}

/**
 * Real-time PCM16 audio effect processor for 8D binaural panning, Slowed+Reverb,
 * Vintage Radio, Bass Boost, Lo-Fi Vinyl, Concert Hall, Nightcore, Vaporwave,
 * 3D Surround, Underwater, and Phone Call styles.
 */
@UnstableApi
class AudioEffectStyleProcessor : BaseAudioProcessor() {

    @Volatile
    var style: AudioEffectStyle = AudioEffectStyle.NONE

    /** Rotation rate multiplier for 8D Audio (0.5x .. 2.5x, default 1.0x ~ 0.14 Hz). */
    @Volatile
    var eightDSpeed: Float = 1.0f

    private var sampleRateHz = 44100
    private var lfoPhase = 0.0
    private var chorusPhase = 0.0
    private var rngState = 0x13579BDF
    private var processingActive = false
    private var borrowedOutput = AudioProcessor.EMPTY_BUFFER

    // 8D Haas & Vaporwave chorus delay buffers
    private var haasL = FloatArray(0)
    private var haasR = FloatArray(0)
    private var haasIdx = 0
    private var chorusL = FloatArray(0)
    private var chorusR = FloatArray(0)
    private var chorusIdx = 0

    // Schroeder stereo reverb (4 parallel combs per channel)
    private var combL1 = FloatArray(0)
    private var combL2 = FloatArray(0)
    private var combL3 = FloatArray(0)
    private var combL4 = FloatArray(0)
    private var combR1 = FloatArray(0)
    private var combR2 = FloatArray(0)
    private var combR3 = FloatArray(0)
    private var combR4 = FloatArray(0)
    private var cIdx1 = 0
    private var cIdx2 = 0
    private var cIdx3 = 0
    private var cIdx4 = 0
    private var dampL1 = 0f
    private var dampL2 = 0f
    private var dampL3 = 0f
    private var dampL4 = 0f
    private var dampR1 = 0f
    private var dampR2 = 0f
    private var dampR3 = 0f
    private var dampR4 = 0f

    // Filter states
    private var hpPrevInL = 0f
    private var hpPrevInR = 0f
    private var hpPrevOutL = 0f
    private var hpPrevOutR = 0f
    private var lp1L = 0f
    private var lp1R = 0f
    private var lp2L = 0f
    private var lp2R = 0f
    private var subLpL = 0f
    private var subLpR = 0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT ||
            inputAudioFormat.channelCount != 2 || inputAudioFormat.sampleRate <= 0
        ) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    private fun ensureBuffersAllocated() {
        val sr = if (inputAudioFormat.sampleRate > 0) inputAudioFormat.sampleRate else sampleRateHz.coerceAtLeast(8000)
        sampleRateHz = sr
        val scale = sr / 44100f

        val haasLen = (sr * 0.002f).roundToInt().coerceAtLeast(16)
        if (haasL.size != haasLen) {
            haasL = FloatArray(haasLen)
            haasR = FloatArray(haasLen)
            haasIdx = 0
        }

        val chorusLen = (sr * 0.025f).roundToInt().coerceAtLeast(64)
        if (chorusL.size != chorusLen) {
            chorusL = FloatArray(chorusLen)
            chorusR = FloatArray(chorusLen)
            chorusIdx = 0
        }

        fun ensureSize(arr: FloatArray, baseSamples: Int): FloatArray {
            val len = (baseSamples * scale).roundToInt().coerceAtLeast(64)
            return if (arr.size != len) FloatArray(len) else arr
        }

        if (combL1.isEmpty() || combL1.size != (1557 * scale).roundToInt().coerceAtLeast(64)) {
            combL1 = ensureSize(combL1, 1557)
            combL2 = ensureSize(combL2, 1617)
            combL3 = ensureSize(combL3, 1491)
            combL4 = ensureSize(combL4, 1422)
            combR1 = ensureSize(combR1, 1557 + 23)
            combR2 = ensureSize(combR2, 1617 + 23)
            combR3 = ensureSize(combR3, 1491 + 23)
            combR4 = ensureSize(combR4, 1422 + 23)
            cIdx1 = 0; cIdx2 = 0; cIdx3 = 0; cIdx4 = 0
        }
    }

    override fun onFlush() {
        ensureBuffersAllocated()
        haasL.fill(0f); haasR.fill(0f); haasIdx = 0
        chorusL.fill(0f); chorusR.fill(0f); chorusIdx = 0
        combL1.fill(0f); combL2.fill(0f); combL3.fill(0f); combL4.fill(0f)
        combR1.fill(0f); combR2.fill(0f); combR3.fill(0f); combR4.fill(0f)
        cIdx1 = 0; cIdx2 = 0; cIdx3 = 0; cIdx4 = 0
        dampL1 = 0f; dampL2 = 0f; dampL3 = 0f; dampL4 = 0f
        dampR1 = 0f; dampR2 = 0f; dampR3 = 0f; dampR4 = 0f

        hpPrevInL = 0f; hpPrevInR = 0f; hpPrevOutL = 0f; hpPrevOutR = 0f
        lp1L = 0f; lp1R = 0f; lp2L = 0f; lp2R = 0f
        subLpL = 0f; subLpR = 0f
        processingActive = false
        borrowedOutput = AudioProcessor.EMPTY_BUFFER
    }

    override fun onReset() {
        onFlush()
        haasL = FloatArray(0); haasR = FloatArray(0)
        chorusL = FloatArray(0); chorusR = FloatArray(0)
        combL1 = FloatArray(0); combL2 = FloatArray(0); combL3 = FloatArray(0); combL4 = FloatArray(0)
        combR1 = FloatArray(0); combR2 = FloatArray(0); combR3 = FloatArray(0); combR4 = FloatArray(0)
    }

    private fun nextRandFloat(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return (x and 0xFFFF) / 32768f - 1f
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val byteCount = inputBuffer.remaining()
        if (byteCount == 0) return
        val activeStyle = style
        borrowedOutput = AudioProcessor.EMPTY_BUFFER

        if (activeStyle == AudioEffectStyle.NONE) {
            if (processingActive) onFlush()
            borrowedOutput = inputBuffer.slice().order(ByteOrder.nativeOrder())
            inputBuffer.position(inputBuffer.limit())
            return
        }
        ensureBuffersAllocated()

        val frameCount = byteCount / 4
        val outputBuffer = replaceOutputBuffer(byteCount)
        inputBuffer.order(ByteOrder.nativeOrder())
        outputBuffer.order(ByteOrder.nativeOrder())
        processingActive = true

        val sr = sampleRateHz.toFloat()
        val lfoInc = (2.0 * PI * (0.14 * eightDSpeed.coerceIn(0.4f, 3.0f))) / sr
        val chorusInc = (2.0 * PI * 0.45) / sr

        val radioHpAlpha = (sr / (sr + 2f * PI.toFloat() * 320f))
        val radioLpAlpha = (1.0 - exp(-2.0 * PI * 3300.0 / sr)).toFloat()
        val phoneHpAlpha = (sr / (sr + 2f * PI.toFloat() * 520f))
        val phoneLpAlpha = (1.0 - exp(-2.0 * PI * 2400.0 / sr)).toFloat()
        val lofiLpAlpha = (1.0 - exp(-2.0 * PI * 5200.0 / sr)).toFloat()
        val subLpAlpha = (1.0 - exp(-2.0 * PI * 115.0 / sr)).toFloat()
        val underLpAlpha = (1.0 - exp(-2.0 * PI * 450.0 / sr)).toFloat()

        repeat(frameCount) {
            val inL = inputBuffer.short.toFloat()
            val inR = inputBuffer.short.toFloat()

            var outL = inL
            var outR = inR

            when (activeStyle) {
                AudioEffectStyle.EIGHT_D -> {
                    val pan = sin(lfoPhase).toFloat()
                    val depth = (0.5f + 0.5f * cos(lfoPhase).toFloat())
                    lfoPhase += lfoInc
                    if (lfoPhase >= 2.0 * PI) lfoPhase -= 2.0 * PI

                    val angle = (pan + 1f) * (PI.toFloat() * 0.25f)
                    val gainL = cos(angle)
                    val gainR = sin(angle)

                    haasL[haasIdx] = inL
                    haasR[haasIdx] = inR
                    val haasSize = haasL.size
                    val delaySamples = ((1f + pan) * 0.5f * (haasSize - 2)).roundToInt().coerceIn(0, haasSize - 1)
                    val delaySamplesR = ((1f - pan) * 0.5f * (haasSize - 2)).roundToInt().coerceIn(0, haasSize - 1)
                    val delayedL = haasL[(haasIdx - delaySamples + haasSize) % haasSize]
                    val delayedR = haasR[(haasIdx - delaySamplesR + haasSize) % haasSize]
                    if (++haasIdx == haasSize) haasIdx = 0

                    val mono = (delayedL + delayedR) * 0.5f
                    val dryL = mono * gainL * (0.78f + 0.22f * depth) + inL * 0.14f
                    val dryR = mono * gainR * (0.78f + 0.22f * depth) + inR * 0.14f

                    val (revL, revR) = processReverb(inL * 0.45f, inR * 0.45f, feedback = 0.72f, damp = 0.35f)
                    outL = dryL * 0.86f + revL * 0.22f
                    outR = dryR * 0.86f + revR * 0.22f
                }

                AudioEffectStyle.SLOWED_REVERB -> {
                    val (revL, revR) = processReverb(inL, inR, feedback = 0.84f, damp = 0.45f)
                    outL = inL * 0.68f + revL * 0.42f
                    outR = inR * 0.68f + revR * 0.42f
                }

                AudioEffectStyle.CONCERT_HALL -> {
                    val mid = (inL + inR) * 0.5f
                    val side = (inL - inR) * 0.5f * 1.30f
                    val (revL, revR) = processReverb(inL, inR, feedback = 0.80f, damp = 0.28f)
                    outL = (mid + side) * 0.72f + revL * 0.34f
                    outR = (mid - side) * 0.72f + revR * 0.34f
                }

                AudioEffectStyle.BASS_BOOST -> {
                    subLpL += subLpAlpha * (inL - subLpL)
                    subLpR += subLpAlpha * (inR - subLpR)
                    val boostedL = inL * 0.76f + subLpL * 0.88f
                    val boostedR = inR * 0.76f + subLpR * 0.88f
                    outL = (tanh((boostedL / 26000f).toDouble()) * 28000.0).toFloat()
                    outR = (tanh((boostedR / 26000f).toDouble()) * 28000.0).toFloat()
                }

                AudioEffectStyle.LOFI_VINYL -> {
                    lp1L += lofiLpAlpha * (inL - lp1L)
                    lp1R += lofiLpAlpha * (inR - lp1R)
                    val r = nextRandFloat()
                    val crackle = if (r > 0.9965f) 1400f else r * 75f
                    outL = (tanh(((lp1L + crackle) / 22000f).toDouble()) * 23000.0).toFloat()
                    outR = (tanh(((lp1R + crackle * 0.8f) / 22000f).toDouble()) * 23000.0).toFloat()
                }

                AudioEffectStyle.RADIO -> {
                    val mono = (inL + inR) * 0.5f
                    val hp = radioHpAlpha * (hpPrevOutL + mono - hpPrevInL)
                    hpPrevInL = mono
                    hpPrevOutL = hp
                    lp1L += radioLpAlpha * (hp - lp1L)
                    lp2L += radioLpAlpha * (lp1L - lp2L)
                    val driven = (tanh((lp2L / 18000f).toDouble()) * 22000.0).toFloat()
                    outL = driven
                    outR = driven
                }

                AudioEffectStyle.PHONE_CALL -> {
                    val mono = (inL + inR) * 0.5f
                    val hp = phoneHpAlpha * (hpPrevOutL + mono - hpPrevInL)
                    hpPrevInL = mono
                    hpPrevOutL = hp
                    lp1L += phoneLpAlpha * (hp - lp1L)
                    lp2L += phoneLpAlpha * (lp1L - lp2L)
                    val driven = (tanh((lp2L / 14000f).toDouble()) * 21000.0).toFloat()
                    outL = driven
                    outR = driven
                }

                AudioEffectStyle.NIGHTCORE -> {
                    val hpL = radioHpAlpha * (hpPrevOutL + inL - hpPrevInL)
                    val hpR = radioHpAlpha * (hpPrevOutR + inR - hpPrevInR)
                    hpPrevInL = inL; hpPrevInR = inR
                    hpPrevOutL = hpL; hpPrevOutR = hpR
                    outL = inL * 0.90f + hpL * 0.16f
                    outR = inR * 0.90f + hpR * 0.16f
                }

                AudioEffectStyle.VAPORWAVE -> {
                    val cSize = chorusL.size
                    chorusL[chorusIdx] = inL
                    chorusR[chorusIdx] = inR
                    val mod = (0.5f + 0.5f * sin(chorusPhase).toFloat())
                    chorusPhase += chorusInc
                    if (chorusPhase >= 2.0 * PI) chorusPhase -= 2.0 * PI

                    val dL = (4 + (mod * (cSize - 8))).roundToInt().coerceIn(1, cSize - 1)
                    val dR = (4 + ((1f - mod) * (cSize - 8))).roundToInt().coerceIn(1, cSize - 1)
                    val wetL = chorusL[(chorusIdx - dL + cSize) % cSize]
                    val wetR = chorusR[(chorusIdx - dR + cSize) % cSize]
                    if (++chorusIdx == cSize) chorusIdx = 0

                    lp1L += lofiLpAlpha * ((inL * 0.65f + wetL * 0.45f) - lp1L)
                    lp1R += lofiLpAlpha * ((inR * 0.65f + wetR * 0.45f) - lp1R)
                    val (revL, revR) = processReverb(lp1L, lp1R, feedback = 0.78f, damp = 0.48f)
                    outL = lp1L * 0.72f + revL * 0.30f
                    outR = lp1R * 0.72f + revR * 0.30f
                }

                AudioEffectStyle.SURROUND_3D -> {
                    val mid = (inL + inR) * 0.5f
                    val side = (inL - inR) * 0.5f * 1.48f
                    val (revL, revR) = processReverb(inL * 0.35f, inR * 0.35f, feedback = 0.62f, damp = 0.30f)
                    outL = (mid + side) * 0.72f + revL * 0.18f
                    outR = (mid - side) * 0.72f + revR * 0.18f
                }

                AudioEffectStyle.UNDERWATER -> {
                    lp1L += underLpAlpha * (inL - lp1L)
                    lp1R += underLpAlpha * (inR - lp1R)
                    lp2L += underLpAlpha * (lp1L - lp2L)
                    lp2R += underLpAlpha * (lp1R - lp2R)
                    val (revL, revR) = processReverb(lp2L, lp2R, feedback = 0.76f, damp = 0.55f)
                    outL = lp2L * 0.80f + revL * 0.25f
                    outR = lp2R * 0.80f + revR * 0.25f
                }

                AudioEffectStyle.NONE -> Unit
            }

            outputBuffer.putShort(outL.coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort())
            outputBuffer.putShort(outR.coerceIn(Short.MIN_VALUE.toFloat(), Short.MAX_VALUE.toFloat()).toInt().toShort())
        }
        if (inputBuffer.hasRemaining()) inputBuffer.position(inputBuffer.limit())
        outputBuffer.flip()
    }

    private fun processReverb(inL: Float, inR: Float, feedback: Float, damp: Float): Pair<Float, Float> {
        val invDamp = 1f - damp
        val xL = inL * 0.25f
        val xR = inR * 0.25f

        val oL1 = combL1[cIdx1]; dampL1 = oL1 * invDamp + dampL1 * damp; combL1[cIdx1] = xL + dampL1 * feedback
        val oR1 = combR1[cIdx1]; dampR1 = oR1 * invDamp + dampR1 * damp; combR1[cIdx1] = xR + dampR1 * feedback
        if (++cIdx1 >= combL1.size) cIdx1 = 0

        val oL2 = combL2[cIdx2]; dampL2 = oL2 * invDamp + dampL2 * damp; combL2[cIdx2] = xL + dampL2 * feedback
        val oR2 = combR2[cIdx2]; dampR2 = oR2 * invDamp + dampR2 * damp; combR2[cIdx2] = xR + dampR2 * feedback
        if (++cIdx2 >= combL2.size) cIdx2 = 0

        val oL3 = combL3[cIdx3]; dampL3 = oL3 * invDamp + dampL3 * damp; combL3[cIdx3] = xL + dampL3 * feedback
        val oR3 = combR3[cIdx3]; dampR3 = oR3 * invDamp + dampR3 * damp; combR3[cIdx3] = xR + dampR3 * feedback
        if (++cIdx3 >= combL3.size) cIdx3 = 0

        val oL4 = combL4[cIdx4]; dampL4 = oL4 * invDamp + dampL4 * damp; combL4[cIdx4] = xL + dampL4 * feedback
        val oR4 = combR4[cIdx4]; dampR4 = oR4 * invDamp + dampR4 * damp; combR4[cIdx4] = xR + dampR4 * feedback
        if (++cIdx4 >= combL4.size) cIdx4 = 0

        return (oL1 + oL2 + oL3 + oL4) * 0.55f to (oR1 + oR2 + oR3 + oR4) * 0.55f
    }

    override fun getOutput(): ByteBuffer {
        val processed = super.getOutput()
        val borrowed = borrowedOutput
        borrowedOutput = AudioProcessor.EMPTY_BUFFER
        return if (borrowed.hasRemaining()) borrowed else processed
    }

    override fun isEnded(): Boolean = super.isEnded() && !borrowedOutput.hasRemaining()
}
