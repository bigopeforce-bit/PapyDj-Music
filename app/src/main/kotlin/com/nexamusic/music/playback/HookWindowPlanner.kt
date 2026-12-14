package com.nexamusic.music.playback

import com.nexamusic.music.playback.smart.TrackAnalysis
import com.nexamusic.music.playback.smart.sectionEntryCandidate
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Pure hook-window calculation helpers for DJ Hook-First Remix mode.
 *
 * Ensures every song longer than [MIN_TRIM_DURATION_MS] enters at a high-energy
 * hook/chorus position well past the intro (never getting stuck in the opening
 * 0-20s even before deep analysis completes) and exits cleanly after the
 * configured playback window.
 */
object HookWindowPlanner {

    const val MIN_TRIM_DURATION_MS = 70_000L
    const val UNKNOWN_DURATION_HOOK_CUE_MS = 45_000L
    private const val END_MARGIN_MS = 6_000L
    private const val MIN_WINDOW_MS = 12_000L

    /**
     * Resolves the hook/drop entry position (in ms) for a track.
     *
     * When [durationMs] is unknown (`<= 0`), falls back to a safe analyzed point
     * past the intro or [UNKNOWN_DURATION_HOOK_CUE_MS] so queued streams do not
     * enter at 0:00 while their headers load.
     */
    fun resolveHookStartMs(analysis: TrackAnalysis, durationMs: Long): Long {
        if (durationMs <= 0L) {
            val earlyUnknownSec = listOf(analysis.mixInTime, analysis.introEndTime)
                .firstOrNull { it.isFinite() && it >= 22.0 }
            return if (earlyUnknownSec != null) {
                (earlyUnknownSec * 1000.0).roundToLong().coerceIn(22_000L, 75_000L)
            } else {
                UNKNOWN_DURATION_HOOK_CUE_MS
            }
        }
        if (durationMs <= MIN_TRIM_DURATION_MS) return 0L

        val durationSec = durationMs / 1000.0
        val minHookMs = maxOf(22_000L, (durationMs * 20L) / 100L)
            .coerceAtMost((durationMs * 40L) / 100L)
        val maxHookMs = ((durationMs * 56L) / 100L).coerceAtLeast(minHookMs)
        val minHookSec = minHookMs / 1000.0
        val maxHookSec = maxHookMs / 1000.0

        val candidateSec = findBestHookSecond(analysis, durationSec, minHookSec, maxHookSec)
        return (candidateSec * 1000.0).roundToLong().coerceIn(minHookMs, maxHookMs)
    }

    /**
     * Computes where the hook playback window should end and crossfade out.
     * Returns null when Hook-First trimming does not apply (short track, zero window,
     * or insufficient remaining audio).
     */
    fun computeHookWindowEndMs(
        hookAnchorMs: Long,
        windowSeconds: Int,
        bpm: Double,
        durationMs: Long,
    ): Long? {
        if (windowSeconds <= 0 || durationMs <= MIN_TRIM_DURATION_MS) return null
        val maxEndMs = (durationMs - END_MARGIN_MS).coerceAtLeast(0L)
        if (maxEndMs <= hookAnchorMs + MIN_WINDOW_MS) return null

        val targetEndMs = (hookAnchorMs + windowSeconds * 1000L).coerceAtMost(maxEndMs)
        if (bpm > 20.0 && bpm.isFinite()) {
            val phraseMs = (60_000.0 / bpm) * 16.0
            val minAcceptableSpanMs = minOf(
                targetEndMs - hookAnchorMs,
                maxOf(15_000L, windowSeconds * 1000L - 3_000L),
            )
            val phrases = ((targetEndMs - hookAnchorMs) / phraseMs).roundToLong().coerceAtLeast(1L)
            val roundedEndMs = (hookAnchorMs + (phrases * phraseMs).roundToLong()).coerceAtMost(maxEndMs)
            val ceilEndMs = (hookAnchorMs + ((phrases + 1L) * phraseMs).roundToLong()).coerceAtMost(maxEndMs)
            val snappedEndMs = if (roundedEndMs - hookAnchorMs >= minAcceptableSpanMs) {
                roundedEndMs
            } else if (ceilEndMs <= (targetEndMs + 8_000L).coerceAtMost(maxEndMs)) {
                ceilEndMs
            } else {
                targetEndMs
            }
            if (snappedEndMs - hookAnchorMs >= minAcceptableSpanMs) {
                return snappedEndMs
            }
        }
        return targetEndMs.takeIf { it > hookAnchorMs + MIN_WINDOW_MS }
    }

    private fun findBestHookSecond(
        analysis: TrackAnalysis,
        durationSec: Double,
        minHookSec: Double,
        maxHookSec: Double,
    ): Double {
        sectionEntryCandidate(analysis)
            ?.time
            ?.takeIf { it.isFinite() && it in minHookSec..maxHookSec }
            ?.let { return it }

        peakEnergyChorusStart(analysis, minHookSec, maxHookSec)?.let { return it }

        analysis.mixInCandidates
            .filter { it.time.isFinite() && it.time in minHookSec..maxHookSec }
            .maxByOrNull { candidate ->
                val typeBoost = when (candidate.type) {
                    "main_drop" -> 0.5
                    "intro_drop" -> 0.35
                    else -> 0.0
                }
                candidate.score + typeBoost
            }
            ?.let { return snapNearBeat(analysis, it.time, minHookSec, maxHookSec) }

        if (analysis.mixInTime.isFinite() && analysis.mixInTime in minHookSec..maxHookSec) {
            return analysis.mixInTime
        }
        if (analysis.introEndTime.isFinite() && analysis.introEndTime in minHookSec..maxHookSec) {
            return analysis.introEndTime
        }

        // Default chorus/hook fallback (~30% of the track) when analysis is partial or unready.
        return durationSec * 0.30
    }

    private fun peakEnergyChorusStart(
        analysis: TrackAnalysis,
        minHookSec: Double,
        maxHookSec: Double,
    ): Double? {
        val curve = analysis.energyCurve
        if (curve.size < 8) return null
        val coveredSec = curve.lastOrNull()?.time ?: return null
        if (coveredSec < minHookSec + 10.0) return null

        val windowSec = 8.0
        var bestStart = -1.0
        var bestScore = -1.0

        for (sample in curve) {
            val t = sample.time
            if (!t.isFinite() || t < minHookSec || t > maxHookSec) continue
            val ahead = curve.filter { it.time in t..(t + windowSec) }
            if (ahead.size < 2) continue
            val meanAhead = ahead.sumOf { it.energy } / ahead.size
            val before = curve.filter { it.time in (t - 6.0)..t }
            val meanBefore = if (before.isNotEmpty()) before.sumOf { it.energy } / before.size else meanAhead
            val step = (meanAhead - meanBefore).coerceAtLeast(0.0)
            val score = meanAhead * 0.7 + step * 0.3
            if (score > bestScore) {
                bestScore = score
                bestStart = t
            }
        }
        return if (bestStart >= minHookSec) {
            snapNearBeat(analysis, bestStart, minHookSec, maxHookSec)
        } else {
            null
        }
    }

    private fun snapNearBeat(
        analysis: TrackAnalysis,
        targetSec: Double,
        minHookSec: Double,
        maxHookSec: Double,
    ): Double {
        val phrase = analysis.phraseBoundaries
            .filter { it.isFinite() && it in minHookSec..maxHookSec }
            .minByOrNull { abs(it - targetSec) }
            ?.takeIf { abs(it - targetSec) <= 4.0 }
        if (phrase != null) return phrase

        val downbeat = analysis.downbeats
            .filter { it.isFinite() && it in minHookSec..maxHookSec }
            .minByOrNull { abs(it - targetSec) }
            ?.takeIf { abs(it - targetSec) <= 1.5 }
        return downbeat ?: targetSec
    }
}
