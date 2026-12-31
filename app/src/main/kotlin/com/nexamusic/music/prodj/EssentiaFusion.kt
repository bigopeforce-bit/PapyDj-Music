package com.nexamusic.music.prodj

import com.nexamusic.music.playback.smart.TrackAnalysis
import com.nexamusic.music.playback.smart.EnergySample
import kotlin.math.abs

/**
 * Conservative bridge into PAPYDJ's existing TrackAnalysis model.
 * Existing mix-in/out, phrase, energy and vocal cues are deliberately preserved.
 */
object EssentiaFusion {
    fun merge(existing: TrackAnalysis, extra: EssentiaAnalysis): TrackAnalysis {
        val takeTempo = extra.hasTempo &&
            (existing.bpm <= 0.0 || (existing.beatConfidence < extra.beatConfidence &&
                abs(existing.bpm - extra.bpm) / extra.bpm <= 0.08))
        val takeKey = extra.hasKey &&
            (existing.key.isBlank() || existing.keyConfidence < extra.keyConfidence)

        return existing.copy(
            bpm = if (takeTempo) extra.bpm else existing.bpm,
            beatInterval = if (takeTempo) 60.0 / extra.bpm else existing.beatInterval,
            beatConfidence = if (takeTempo) extra.beatConfidence else existing.beatConfidence,
            downbeats = if (takeTempo && existing.downbeats.isEmpty()) {
                extra.beatTimesSeconds.filterIndexed { index, _ -> index % 4 == 0 }.toList()
            } else existing.downbeats,
            key = if (takeKey) "${extra.key} ${extra.scale}".trim() else existing.key,
            keyConfidence = if (takeKey) extra.keyConfidence else existing.keyConfidence
        )
    }
}

/** Safe default: never request extreme stretch to force an uncertain match. */
object ProDjTempoPolicy {
    fun allowedRatio(sourceBpm: Double, targetBpm: Double, confidence: Double): Double? {
        if (sourceBpm !in 50.0..220.0 || targetBpm !in 50.0..220.0 || confidence < 0.65) return null
        val ratio = targetBpm / sourceBpm
        return ratio.takeIf { it in 0.92..1.08 }
    }
}
