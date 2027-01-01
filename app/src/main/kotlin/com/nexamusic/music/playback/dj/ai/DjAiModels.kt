package com.nexamusic.music.playback.dj.ai

import com.nexamusic.music.playback.dj.DeckId
import com.nexamusic.music.playback.dj.DjEffectType

enum class DjAiMode { OFF, ASSISTANT, AUTONOMOUS }

enum class DjPersonality(val label: String) {
    AFROBEATS("Afrobeats"),
    AFRO_POP("Afro Pop"),
    AMAPIANO("Amapiano"),
    CLUB("Club"),
    EDM("EDM"),
    HIP_HOP("Hip-Hop"),
    LOUNGE("Lounge"),
    OPEN_FORMAT("Open Format"),
}

enum class TransitionFlavor(val label: String) {
    SMOOTH_BLEND("Smooth Blend"),
    QUICK_CUT("Quick Cut"),
    ECHO_OUT("Echo Out"),
    FILTER_SWEEP("Filter Sweep"),
    BACKSPIN("Backspin"),
    BASS_SWAP("Bass Swap"),
    DROP_SWAP("Drop Swap"),
}

enum class TransitionStylePref(val label: String) { AUTO("Auto"), SMOOTH_BLEND("Smooth"), BASS_SWAP("Bass Swap"), FILTER_SWEEP("Filter"), DROP_SWAP("Drop"), QUICK_CUT("Quick Cut"), ECHO_OUT("Echo Out"), BACKSPIN("Backspin") }
enum class EnergyCurvePreset(val label: String) { AUTO("Auto Arc"), WARMUP("Warmup"), BUILD("Build"), PEAK("Peak"), COOLDOWN("Cooldown"), DETTY_DECEMBER("Detty December") }

data class DjAiUiState(
    val mode: DjAiMode = DjAiMode.OFF,
    val personality: DjPersonality = DjPersonality.OPEN_FORMAT,
    val running: Boolean = false,
    val status: String = "AI DJ idle",
    val activity: String = "",
    val nextTrackTitle: String? = null,
    val nextTrackArtist: String? = null,
    val plannedTransitionSec: Int? = null,
    val lastAction: String = "",
    val suggestions: List<String> = emptyList(),
    val mixingIntensity: Float = 0.6f,
    val effectsIntensity: Float = 0.5f,
    val autoDrums: Boolean = true,
    val autoEffects: Boolean = true,
    val energyTarget: Float = 0.7f,
    /** Hook-first, rapid mixtape-style auto mixing (like a Detty December Amapiano/hype mixtape). */
    val mixtapeMode: Boolean = true,
    /** Target hook-first segment length in seconds during Mixtape Auto-Mix (matches ~2-minute mixtape cuts). */
    val mixtapeSegmentSeconds: Int = 105,
    val history: List<String> = emptyList(),
    val armedAction: String = "",
    /** Exact action APPLY will commit in assistant mode; shown before the user commits. */
    val preview: String = "",
    val transitionStyle: TransitionStylePref = TransitionStylePref.AUTO,
    val transitionLengthSec: Int = 10,
    val energyPreset: EnergyCurvePreset = EnergyCurvePreset.DETTY_DECEMBER,
    val autoLeveling: Boolean = true,
    val harmonicMatching: Boolean = true,
    val preCuePreview: Boolean = true,
    val compatibleNext: List<String> = emptyList(),
)

data class DjAiDecisionLog(
    val atMs: Long = System.currentTimeMillis(),
    val message: String,
)
