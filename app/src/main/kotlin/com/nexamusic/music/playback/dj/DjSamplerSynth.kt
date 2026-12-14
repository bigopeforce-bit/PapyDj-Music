package com.nexamusic.music.playback.dj

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

enum class DjSamplePad(val label: String) {
    AIRHORN("AIRHORN"),
    RISER("RISER"),
    SWEEP("SWEEP"),
    KICK("KICK"),
    CLAP("CLAP"),
    SNARE("SNARE"),
    LASER("LASER"),
    HYPE("DROP HIT"),
}

/**
 * Zero-asset synthesized PCM16 DJ performance sampler using low-latency [AudioTrack].
 */
class DjSamplerSynth(
    private val scope: CoroutineScope,
    private val onSamplePcm: ((ShortArray) -> Unit)? = null,
) {
    private val sampleRate = 44100
    private val cache = HashMap<DjSamplePad, ShortArray>()

    fun trigger(pad: DjSamplePad) {
        scope.launch(Dispatchers.IO) {
            val pcm = cache.getOrPut(pad) { synthesize(pad) }
            onSamplePcm?.invoke(pcm)
            runCatching {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                val durationMs = (pcm.size * 1000L) / sampleRate
                kotlinx.coroutines.delay(durationMs + 80L)
                track.stop()
                track.release()
            }
        }
    }

    private fun synthesize(pad: DjSamplePad): ShortArray {
        val durationSec = when (pad) {
            DjSamplePad.AIRHORN -> 0.55
            DjSamplePad.RISER -> 0.75
            DjSamplePad.SWEEP -> 0.55
            DjSamplePad.KICK -> 0.25
            DjSamplePad.CLAP -> 0.22
            DjSamplePad.SNARE -> 0.24
            DjSamplePad.LASER -> 0.30
            DjSamplePad.HYPE -> 0.35
        }
        val n = (sampleRate * durationSec).toInt()
        val out = ShortArray(n)
        val rng = Random(pad.ordinal * 97 + 13)
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val env = exp(-t * when (pad) {
                DjSamplePad.KICK -> 14.0
                DjSamplePad.CLAP, DjSamplePad.SNARE -> 16.0
                DjSamplePad.RISER -> 1.2
                else -> 4.5
            })
            val s = when (pad) {
                DjSamplePad.AIRHORN -> {
                    val f1 = sin(2.0 * PI * 440.0 * t)
                    val f2 = sin(2.0 * PI * 554.37 * t)
                    val f3 = sin(2.0 * PI * 659.25 * t)
                    ((f1 + f2 + f3) / 3.0).coerceIn(-0.9, 0.9) * env
                }
                DjSamplePad.RISER -> {
                    val freq = 220.0 + 1400.0 * (t / durationSec)
                    sin(2.0 * PI * freq * t) * (t / durationSec) * 0.7
                }
                DjSamplePad.SWEEP -> {
                    val freq = 1400.0 * exp(-t * 4.5) + 80.0
                    (sin(2.0 * PI * freq * t) * 0.5 + (rng.nextDouble() * 2 - 1) * 0.35) * env
                }
                DjSamplePad.KICK -> {
                    val freq = 160.0 * exp(-t * 28.0) + 46.0
                    sin(2.0 * PI * freq * t) * env
                }
                DjSamplePad.CLAP -> {
                    val burst = if ((t * 1000) % 24 < 12) 1.0 else 0.4
                    (rng.nextDouble() * 2 - 1) * burst * env
                }
                DjSamplePad.SNARE -> {
                    val tone = sin(2.0 * PI * 190.0 * t) * 0.45
                    val noise = (rng.nextDouble() * 2 - 1) * 0.55
                    (tone + noise) * env
                }
                DjSamplePad.LASER -> {
                    val freq = 2200.0 * exp(-t * 10.0) + 180.0
                    sin(2.0 * PI * freq * t) * env
                }
                DjSamplePad.HYPE -> {
                    val sub = sin(2.0 * PI * 65.0 * t) * 0.65
                    val snap = sin(2.0 * PI * 880.0 * t) * exp(-t * 22.0) * 0.35
                    (sub + snap) * env
                }
            }
            out[i] = (s * 24000.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }
}
