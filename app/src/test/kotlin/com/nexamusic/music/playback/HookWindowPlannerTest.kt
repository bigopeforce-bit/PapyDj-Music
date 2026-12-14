package com.nexamusic.music.playback

import com.nexamusic.music.playback.smart.EnergySample
import com.nexamusic.music.playback.smart.MixCandidate
import com.nexamusic.music.playback.smart.TrackAnalysis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HookWindowPlannerTest {

    @Test
    fun `early head-pass intro timestamp does not trap hook inside first 25 seconds`() {
        val analysis = TrackAnalysis(
            status = TrackAnalysis.STATUS_READY,
            duration = 200.0,
            bpm = 128.0,
            mixInTime = 13.5,
            introEndTime = 14.0,
        )

        val hookStartMs = HookWindowPlanner.resolveHookStartMs(analysis, 200_000L)
        assertTrue("Expected hook past intro (>= 40s), got $hookStartMs", hookStartMs >= 40_000L)
    }

    @Test
    fun `prefers section energy step-up chorus over intro cues`() {
        val curve = (0..199).map { sec ->
            val energy = when {
                sec < 64 -> 0.25
                sec in 64..115 -> 0.95
                else -> 0.55
            }
            EnergySample(sec.toDouble(), energy)
        }
        val analysis = TrackAnalysis(
            status = TrackAnalysis.STATUS_READY,
            duration = 200.0,
            bpm = 120.0,
            mixInTime = 14.0,
            phraseBoundaries = (1..11).map { it * 16.0 },
            energyCurve = curve,
        )

        val hookStartMs = HookWindowPlanner.resolveHookStartMs(analysis, 200_000L)
        assertEquals(64_000L, hookStartMs)
    }

    @Test
    fun `finds mid-phrase energy drop via peak energy chorus detector`() {
        val curve = (0..199).map { sec ->
            val energy = when {
                sec < 56 -> 0.25
                sec in 56..115 -> 0.95
                else -> 0.55
            }
            EnergySample(sec.toDouble(), energy)
        }
        val analysis = TrackAnalysis(
            status = TrackAnalysis.STATUS_READY,
            duration = 200.0,
            bpm = 120.0,
            mixInTime = 14.0,
            phraseBoundaries = (1..11).map { it * 16.0 },
            energyCurve = curve,
        )

        val hookStartMs = HookWindowPlanner.resolveHookStartMs(analysis, 200_000L)
        assertEquals(56_000L, hookStartMs)
    }

    @Test
    fun `uses main_drop candidate inside valid hook band`() {
        val analysis = TrackAnalysis(
            status = TrackAnalysis.STATUS_READY,
            duration = 210.0,
            bpm = 124.0,
            mixInCandidates = listOf(
                MixCandidate(time = 15.0, score = 0.9, type = "pickup"),
                MixCandidate(time = 58.0, score = 0.85, type = "main_drop"),
            ),
        )

        val hookStartMs = HookWindowPlanner.resolveHookStartMs(analysis, 210_000L)
        assertEquals(58_000L, hookStartMs)
    }

    @Test
    fun `unknown duration queued track defaults to safe hook cue past opening`() {
        val unknown = HookWindowPlanner.resolveHookStartMs(TrackAnalysis(), 0L)
        assertEquals(HookWindowPlanner.UNKNOWN_DURATION_HOOK_CUE_MS, unknown)
    }

    @Test
    fun `short track under 70 seconds starts at beginning`() {
        val hookStartMs = HookWindowPlanner.resolveHookStartMs(TrackAnalysis(), 55_000L)
        assertEquals(0L, hookStartMs)
        assertNull(HookWindowPlanner.computeHookWindowEndMs(0L, 45, 120.0, 55_000L))
    }

    @Test
    fun `computes full hook playback window without truncating early`() {
        val endMs = HookWindowPlanner.computeHookWindowEndMs(
            hookAnchorMs = 60_000L,
            windowSeconds = 65,
            bpm = 128.0,
            durationMs = 210_000L,
        )
        requireNotNull(endMs)
        val spanMs = endMs - 60_000L
        assertTrue("Expected >= 62s window for 65s default, got $spanMs", spanMs >= 62_000L)
        assertTrue("Expected end before tail margin, got $endMs", endMs <= 204_000L)
    }
}
