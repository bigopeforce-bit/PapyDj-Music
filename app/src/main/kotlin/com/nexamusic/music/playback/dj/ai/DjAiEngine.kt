package com.nexamusic.music.playback.dj.ai

import android.content.Context
import com.nexamusic.music.playback.dj.CrossfaderCurve
import com.nexamusic.music.playback.dj.DeckId
import com.nexamusic.music.playback.dj.DeckUiState
import com.nexamusic.music.playback.dj.DjConsoleState
import com.nexamusic.music.playback.dj.DjEffectType
import com.nexamusic.music.playback.dj.DjRemixDeckController
import com.nexamusic.music.playback.dj.DjSamplePad
import com.nexamusic.music.playback.dj.QueueTrackRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Real autonomous/assistant DJ brain layered on top of DjRemixDeckController.
 * It drives the actual decks/crossfader/EQ/FX/sampler (no UI-only simulation).
 * Timing is anchored to analyzed beat grids (anchorBeatMs/bpm) when available.
 */
class DjAiEngine(
    private val context: Context,
    private val scope: CoroutineScope,
    private val controller: DjRemixDeckController,
) {
    private val prefs = context.getSharedPreferences("papydj_ai_dj", Context.MODE_PRIVATE)

    private val _ui = MutableStateFlow(loadUiState())
    val ui: StateFlow<DjAiUiState> = _ui.asStateFlow()

    private var loopJob: Job? = null
    private var observeJob: Job? = null
    private var lastTransitionAtMs: Long = prefs.getLong("lastTransitionAtMs", 0L)
    private var lastDrumAtMs: Long = 0L
    private var lastPrepMediaId: String? = null
    private var pendingTransition: PendingTransition? = null
    /** Hook-first anchor position (ms) for each deck during mixtape auto-mixing. */
    private val hookAnchors = HashMap<DeckId, Long>()
    private var mixtapeStartedAtMs: Long = 0L
    private var mixtapeMixCount: Int = 0
    /** Invalidates delayed one-shot actions when the user takes over or the DJ stops. */
    private var actionGeneration: Int = 0
    private val recentMediaIds = ArrayDeque<String>().also { q ->
        prefs.getString("recentMediaIds", "")?.split("|")?.filter { it.isNotBlank() }?.takeLast(30)?.forEach { q.addLast(it) }
    } // avoid repeats

    private data class PendingTransition(
        val from: DeckId,
        val to: DeckId,
        val startAtMs: Long,
        val durationMs: Long,
        val flavor: TransitionFlavor,
        val previousCurve: CrossfaderCurve = CrossfaderCurve.EQUAL_POWER,
        val previousCrossfader: Float = 0f,
        val previousFromLow: Float = 0f,
        val previousFromMid: Float = 0f,
        val previousFromHigh: Float = 0f,
        val previousFromFilter: Float = 0f,
        val previousToLow: Float = 0f,
        val previousToMid: Float = 0f,
        val previousToHigh: Float = 0f,
        val previousToFilter: Float = 0f,
    )

    /** Effects enabled by this AI engine, never effects that were already active. */
    private val aiOwnedEffects = mutableMapOf<DeckId, MutableSet<DjEffectType>>()

    fun startObserving() {
        if (observeJob != null) return
        observeJob = scope.launch {
            controller.state.collectLatest { st ->
                if (_ui.value.mode != DjAiMode.OFF) {
                    refreshSuggestions(st)
                }
            }
        }
    }

    fun setMode(mode: DjAiMode) {
        val leavingAutonomous = _ui.value.mode == DjAiMode.AUTONOMOUS && mode != DjAiMode.AUTONOMOUS
        if (leavingAutonomous) {
            // Cancel delayed actions and restore the exact mixer state captured when
            // the current transition began before handing the console back to the DJ.
            actionGeneration++
            cleanupAiArtifacts()
        }
        when (mode) {
            DjAiMode.OFF -> {
                _ui.update { it.copy(mode = mode, running = false) }
                persist()
                stop("AI DJ turned off")
            }
            DjAiMode.ASSISTANT -> {
                _ui.update { it.copy(mode = mode, running = false) }
                persist()
                _ui.update { it.copy(running = false, status = "Assistant ready", activity = "Watching decks and suggesting moves", plannedTransitionSec = null, armedAction = "", preview = "") }
                ensureLoop()
            }
            DjAiMode.AUTONOMOUS -> {
                // Full autonomous start (enables drums/FX and kicks the machine now).
                startAutonomous()
            }
        }
    }

    fun startAutonomous() {
        actionGeneration++
        pendingTransition = null
        lastTransitionAtMs = 0L
        mixtapeStartedAtMs = System.currentTimeMillis()
        mixtapeMixCount = 0
        hookAnchors.clear()
        _ui.update {
            it.copy(
                mode = DjAiMode.AUTONOMOUS,
                running = true,
                autoDrums = true,
                autoEffects = true,
                status = if (it.mixtapeMode) "Mixtape Auto-DJ active" else "Autonomous DJ active",
                activity = "Starting the machine: loading decks and picking the next mix",
                armedAction = "",
                preview = "",
            )
        }
        persist()
        ensureLoop()
        // Kick off immediately so START feels instant (load/play/prep/mix), not after the first 450ms tick.
        scope.launch {
            try {
                controller.refreshProDjStatus()
                controller.preAnalyzeUpcoming()
                val st = controller.state.value
                val (active, standby) = activeStandby(st)
                ensurePlayback(st, active, standby)
                val fresh = controller.state.value
                val (a2, s2) = activeStandby(fresh)
                if (_ui.value.mixtapeMode) parkAtHook(a2.id, force = true)
                maybePrepStandby(fresh, a2, s2, force = true)
                val fresh2 = controller.state.value
                val (a3, s3) = activeStandby(fresh2)
                if (_ui.value.mixtapeMode) parkAtHook(s3.id, force = true, announce = false)
                if (a3.mediaId != null && !a3.isPlaying && s3.mediaId == null) {
                    // If only one deck is loaded, make sure it's actually playing.
                    ai { controller.togglePlayPause(a3.id) }
                    ai { controller.setCrossfader(if (a3.id == DeckId.A) -1f else 1f) }
                }
                _ui.update { state ->
                    if (state.mode == DjAiMode.AUTONOMOUS && state.running) {
                        state.copy(activity = if (state.mixtapeMode) {
                            "Mixtape Auto-DJ: hook-first ${state.mixtapeSegmentSeconds}s segments, beat-matched mixouts"
                        } else "Auto DJ running: mixing songs and adding beats automatically")
                    } else state
                }
            } catch (_: Throwable) {
                _ui.update { it.copy(status = "Autonomous DJ active", activity = "Recovered and continuing") }
            }
        }
    }

    fun startAssistant() {
        _ui.update { it.copy(mode = DjAiMode.ASSISTANT, running = false, status = "Assistant ready", activity = "Waiting for your move") }
        persist()
        ensureLoop()
    }

    fun stop(reason: String = "AI DJ stopped") {
        loopJob?.cancel(); loopJob = null
        actionGeneration++
        cleanupAiArtifacts()
        _ui.update { it.copy(running = false, status = reason, activity = "", plannedTransitionSec = null, armedAction = "", preview = "") }
        persist()
    }

    fun takeManualControl() {
        // immediate: stop issuing new autonomous commands, undo AI-applied artifacts, preserve audio
        loopJob?.cancel(); loopJob = null
        actionGeneration++
        cleanupAiArtifacts()
        _ui.update { it.copy(mode = DjAiMode.ASSISTANT, running = false, status = "Manual control", activity = "You are in control; AI standing by", plannedTransitionSec = null, armedAction = "", preview = "") }
        persist()
        ensureLoop() // keep assistant suggestions alive
    }

    /** Called by controller when the human touches real console controls. */
    fun onUserConsoleAction(action: String) {
        if (_ui.value.mode == DjAiMode.AUTONOMOUS && _ui.value.running) {
            loopJob?.cancel(); loopJob = null
            actionGeneration++
            cleanupAiArtifacts()
            _ui.update { it.copy(mode = DjAiMode.ASSISTANT, running = false, status = "Manual control", activity = "Manual override: $action", lastAction = "Took over after $action", plannedTransitionSec = null, armedAction = "", preview = "") }
            logDecision("Manual override: $action")
            persist()
            ensureLoop()
        }
    }

    /**
     * Undo only what the AI applied to the live decks — filters, EQ and any transition FX —
     * so a manual takeover never inherits a half-finished AI mix. Playback is left untouched.
     */
    private fun cleanupAiArtifacts() {
        val tr = pendingTransition
        if (tr != null) {
            runCatching { clearTransitionFx(tr.to, tr.from, tr.flavor) }
            runCatching { ai { controller.setCrossfaderCurve(tr.previousCurve) } }
            runCatching { ai { controller.setCrossfader(tr.previousCrossfader) } }
        }
        // Restore the exact EQ/filter state captured before the transition. If no
        // transition is pending, leave the DJ's current mixer settings untouched.
        if (tr != null) restoreTransitionDeckState(tr)
        // Remove only effects that this engine enabled; preserve pre-existing user FX.
        listOf(DeckId.A, DeckId.B).forEach { id ->
            aiOwnedEffects[id]?.toList()?.forEach { effect ->
                runCatching {
                    if (effect in deck(id).activeEffects) ai { controller.toggleEffect(id, effect) }
                }
            }
        }
        aiOwnedEffects.clear()
        pendingTransition = null
    }

    private fun restoreTransitionDeckState(tr: PendingTransition) {
        runCatching {
            ai {
                controller.setEq(tr.from, tr.previousFromLow, tr.previousFromMid, tr.previousFromHigh)
                controller.setFilter(tr.from, tr.previousFromFilter)
                controller.setEq(tr.to, tr.previousToLow, tr.previousToMid, tr.previousToHigh)
                controller.setFilter(tr.to, tr.previousToFilter)
            }
        }
    }

    private fun cancelPendingTransition(reason: String) {
        val tr = pendingTransition ?: return
        runCatching { clearTransitionFx(tr.to, tr.from, tr.flavor) }
        runCatching { ai { controller.setCrossfaderCurve(tr.previousCurve) } }
        runCatching { ai { controller.setCrossfader(tr.previousCrossfader) } }
        restoreTransitionDeckState(tr)
        pendingTransition = null
        actionGeneration++
        _ui.update { it.copy(plannedTransitionSec = null, activity = reason, lastAction = "Transition cancelled") }
        logDecision(reason)
    }

    private inline fun <T> ai(block: () -> T): T {
        controller.aiDriving = true
        return try { block() } finally { controller.aiDriving = false }
    }

    fun setPersonality(p: DjPersonality) { _ui.update { it.copy(personality = p, lastAction = "Personality: ${p.label}") }; persist() }
    fun setMixingIntensity(v: Float) { _ui.update { it.copy(mixingIntensity = v.coerceIn(0f,1f)) }; persist() }
    fun setEffectsIntensity(v: Float) { _ui.update { it.copy(effectsIntensity = v.coerceIn(0f,1f)) }; persist() }
    fun setEnergyTarget(v: Float) { _ui.update { it.copy(energyTarget = v.coerceIn(0f,1f)) }; persist() }
    fun setAutoDrums(v: Boolean) { _ui.update { it.copy(autoDrums = v) }; persist() }
    fun setAutoEffects(v: Boolean) { _ui.update { it.copy(autoEffects = v) }; persist() }
    fun setMixtapeMode(v: Boolean) {
        _ui.update { it.copy(mixtapeMode = v, lastAction = if (v) "Mixtape Auto-Mix ON" else "Mixtape Auto-Mix OFF") }
        persist()
    }
    fun setMixtapeSegmentSeconds(v: Int) {
        _ui.update { it.copy(mixtapeSegmentSeconds = v.coerceIn(45, 180), lastAction = "Mixtape segment: ${v}s") }
        persist()
    }
    fun setTransitionStyle(v: TransitionStylePref) { _ui.update { it.copy(transitionStyle = v, lastAction = "Transition: ${v.label}") }; persist() }
    fun setTransitionLengthSec(v: Int) { _ui.update { it.copy(transitionLengthSec = v.coerceIn(2, 24), lastAction = "Transition length: ${v}s") }; persist() }
    fun setEnergyPreset(v: EnergyCurvePreset) { _ui.update { it.copy(energyPreset = v, lastAction = "Energy curve: ${v.label}") }; persist() }
    fun setAutoLeveling(v: Boolean) { _ui.update { it.copy(autoLeveling = v, lastAction = if (v) "Auto leveling ON" else "Auto leveling OFF") }; persist() }
    fun setHarmonicMatching(v: Boolean) { _ui.update { it.copy(harmonicMatching = v, lastAction = if (v) "Harmonic matching ON" else "Harmonic matching OFF") }; persist() }
    fun setPreCuePreview(v: Boolean) { _ui.update { it.copy(preCuePreview = v, lastAction = if (v) "Pre-cue preview ON" else "Pre-cue preview OFF") }; persist() }

    /** One-tap automatic start used by DJ start buttons: enables all automatic assist features. */
    fun startAutoDj(personality: DjPersonality? = null) {
        if (personality != null) setPersonality(personality)
        _ui.update {
            it.copy(
                autoDrums = true,
                autoEffects = true,
                autoLeveling = true,
                harmonicMatching = true,
                preCuePreview = true,
                mixtapeMode = true,
                transitionStyle = TransitionStylePref.AUTO,
                energyPreset = if (personality == DjPersonality.AMAPIANO || personality == DjPersonality.AFROBEATS) EnergyCurvePreset.DETTY_DECEMBER else it.energyPreset,
                energyTarget = when (personality) {
                    DjPersonality.AMAPIANO, DjPersonality.AFROBEATS, DjPersonality.CLUB, DjPersonality.EDM -> max(it.energyTarget, 0.78f)
                    DjPersonality.LOUNGE -> 0.55f
                    else -> max(it.energyTarget, 0.7f)
                },
                mixingIntensity = max(it.mixingIntensity, 0.68f),
                effectsIntensity = max(it.effectsIntensity, 0.55f),
            )
        }
        persist()
        startAutonomous()
    }

    fun requestSuggestion(prompt: String) {
        val st = controller.state.value
        val p = prompt.lowercase().trim()
        // Ordered checks: feature-specific stops and negations come before a generic
        // "stop" so "stop drums" / "stop effects" never kill the whole DJ session.
        // The action text is the single source of truth for both the echo and the log.
        val action: String = when {
            "drum off" in p || "stop drum" in p -> { setAutoDrums(false); "Auto drums disabled" }
            "mixtape off" in p || "full song" in p -> { setMixtapeMode(false); "Full-song auto-mix enabled" }
            "mixtape" in p || "hook first" in p || "detty december" in p -> { setMixtapeMode(true); "Mixtape Auto-Mix enabled (hook-first)" }
            "fx off" in p || "effects off" in p || "stop fx" in p || "stop effect" in p -> { setAutoEffects(false); "Auto FX disabled" }
            "stop mix" in p || "cancel mix" in p || "stop transition" in p -> { cancelPendingTransition("Mix cancelled — deck controls restored"); "Mix cancelled" }
            "loop" in p && ("off" in p || "exit" in p || "stop" in p) -> {
                val (active, _) = activeStandby(st)
                ai { controller.exitLoop(active.id) }
                "Loop off on Deck ${active.id.name}"
            }
            "start" in p && ("auto" in p || "autonomous" in p || "dj" in p) -> { startAutonomous(); "Autonomous DJ started" }
            "assistant" in p -> { startAssistant(); "Assistant ready" }
            "stop" in p && !("loop" in p) && !("drum" in p) && !("fx" in p) && !("effect" in p) && !("mix" in p) && !("transition" in p) -> { stop("Stopped by command"); "AI DJ stopped" }
            "manual" in p || "take control" in p -> { takeManualControl(); "Manual control — AI standing by" }
            "cancel arm" in p -> { cancelArmedMix(); "Armed mix cancelled" }
            "arm" in p -> { armMixWindow(); "Mix armed for next window" }
            "afro mix" in p || "afro songs" in p || ("afro" in p && "mix" in p) -> {
                setPersonality(DjPersonality.AFROBEATS)
                setAutoDrums(true); setAutoEffects(true)
                startAutonomous()
                "Afro mix started (Afrobeats mode, auto drums/FX on)"
            }
            "amapiano mix" in p -> {
                setPersonality(DjPersonality.AMAPIANO)
                setAutoDrums(true); setAutoEffects(true)
                startAutonomous()
                "Amapiano mix started (auto drums/FX on)"
            }
            "amapiano" in p || "piano" in p -> { setPersonality(DjPersonality.AMAPIANO); "Personality: Amapiano" }
            "afro pop" in p || "afropop" in p -> { setPersonality(DjPersonality.AFRO_POP); "Personality: Afro Pop" }
            "afrobeats" in p || "afro" in p -> { setPersonality(DjPersonality.AFROBEATS); "Personality: Afrobeats" }
            "club" in p -> { setPersonality(DjPersonality.CLUB); "Personality: Club" }
            "edm" in p -> { setPersonality(DjPersonality.EDM); "Personality: EDM" }
            "hip" in p -> { setPersonality(DjPersonality.HIP_HOP); "Personality: Hip-Hop" }
            "lounge" in p -> { setPersonality(DjPersonality.LOUNGE); "Personality: Lounge" }
            "open" in p -> { setPersonality(DjPersonality.OPEN_FORMAT); "Personality: Open Format" }
            "more energy" in p || "hype" in p -> { setEnergyTarget((_ui.value.energyTarget + 0.15f).coerceAtMost(1f)); "Energy raised" }
            "calm" in p || "less energy" in p -> { setEnergyTarget((_ui.value.energyTarget - 0.15f).coerceAtLeast(0.2f)); "Energy lowered" }
            "transition" in p || "mix" in p -> { triggerTransitionNow(st); "Mix triggered" }
            "prepare" in p || "next" in p -> { prepareNext(st); "Next track prepared" }
            "sync" in p -> { syncStandby(); "Standby deck synced to active" }
            "sort queue" in p || "sort" in p -> {
                val n = ai { controller.sortQueueHarmonically() }
                if (n > 0) "Queue sorted by BPM ($n tracks)" else "Not enough upcoming tracks to sort"
            }
            "loop" in p -> {
                val (active, _) = activeStandby(st)
                ai { controller.toggleLoop(active.id, 4f) }
                "4-beat loop toggled on Deck ${active.id.name}"
            }
            "backspin" in p -> {
                val (active, _) = activeStandby(st)
                ai { controller.triggerBackspin(active.id) }
                "Backspin on Deck ${active.id.name}"
            }
            "vocal" in p || "instrumental" in p || "acapella" in p -> {
                val (active, _) = activeStandby(st)
                ai { controller.toggleInstrumental(active.id) }
                "Instrumental/vocal mode toggled on Deck ${active.id.name}"
            }
            "key lock" in p || "keylock" in p -> {
                val (active, _) = activeStandby(st)
                ai { controller.toggleKeyLock(active.id) }
                "Key lock toggled on Deck ${active.id.name}"
            }
            "play" in p || "pause" in p -> {
                val (active, _) = activeStandby(st)
                if (active.mediaId != null) ai { controller.togglePlayPause(active.id) }
                "Playback toggled"
            }
            "what next" in p || "status" in p -> {
                val (active, standby) = activeStandby(st)
                val next = _ui.value.nextTrackTitle ?: "none prepared"
                "Active: ${active.title ?: "empty"} | Standby: ${standby.title ?: "empty"} | Next: $next"
            }
            "drum" in p -> { setAutoDrums(true); "Auto drums enabled" }
            "fx" in p || "effect" in p -> { setAutoEffects(true); "Auto FX enabled" }
            "help" in p || "commands" in p -> "Commands: start auto, assistant, stop, manual, mix now, next, prepare, sort queue, more energy, calm, arm, sync, play/pause, loop, loop off, backspin, instrumental, key lock, drum off/on, fx off/on, afrobeats/club/edm/hip-hop/lounge/open, status"
            else -> "Unknown command — say \"help\" for the command list"
        }
        _ui.update { it.copy(lastAction = action, suggestions = (listOf(action) + it.suggestions).take(6)) }
        logDecision("Command \"$prompt\": $action")
    }

    fun prepareNext(st: DjConsoleState = controller.state.value) {
        val (active, standby) = activeStandby(st)
        val next = pickNextTrack(st, active, standby)
        if (next != null) {
            _ui.update { it.copy(activity = "Preparing ${next.title} on Deck ${standby.id.name}") }
            ai { controller.loadQueueIndexToDeck(next.index, standby.id) }
            lastPrepMediaId = next.mediaId
            rememberTrack(next.mediaId)
            // align tempo for smoother mix (real engine tempo control)
            if (active.bpm > 0f) {
                ai { controller.syncBpm(standby.id) }
            }
            ai { controller.setEq(standby.id, 0f, 0f, -2f) } // slight HF rolloff before entry
            _ui.update { it.copy(nextTrackTitle = next.title, nextTrackArtist = next.artist, lastAction = "Prepared ${next.title} on Deck ${standby.id.name}", activity = "Next track ready on Deck ${standby.id.name}") }
            logDecision("Prepared ${next.title} on Deck ${standby.id.name}")
        } else {
            // fallback: let controller pick next from queue order
            ai { controller.loadNextFromQueue(standby.id) }
            _ui.update { it.copy(lastAction = "Prepared next queue track on Deck ${standby.id.name}", activity = "Prepared fallback next track") }
        }
    }

    fun triggerTransitionNow(st: DjConsoleState = controller.state.value) {
        if (pendingTransition != null) return
        val (active, standby) = activeStandby(st)
        if (standby.mediaId == null) {
            prepareNext(st)
            val gen = actionGeneration
            scope.launch {
                delay(800)
                if (gen != actionGeneration) return@launch // user took over while we were preparing
                val fresh = controller.state.value
                val (a2, s2) = activeStandby(fresh)
                if (s2.mediaId == null || a2.mediaId == null) {
                    _ui.update { it.copy(status = "Cannot mix yet", activity = "Load tracks on both decks first") }
                    return@launch
                }
                val flavor = flavorFor(_ui.value)
                beginTransition(a2.id, s2.id, flavor, fresh)
            }
            return
        }
        if (active.mediaId == null) {
            _ui.update { it.copy(status = "Cannot mix yet", activity = "Load tracks on both decks first") }
            return
        }
        val flavor = flavorFor(_ui.value)
        beginTransition(active.id, standby.id, flavor, st)
    }

    fun prepareSuggestedNext() {
        prepareNext(controller.state.value)
    }

    /** Beatmatch the standby deck to the active deck (real tempo control). */
    fun syncStandby() {
        val st = controller.state.value
        val (active, standby) = activeStandby(st)
        if (standby.mediaId == null) {
            _ui.update { it.copy(status = "Cannot sync", activity = "Load a track on the standby deck first") }
            return
        }
        if (active.bpm > 0f && standby.bpm > 0f) {
            ai { controller.syncBpm(standby.id) }
            _ui.update { it.copy(lastAction = "Synced Deck ${standby.id.name} to ${active.bpm.roundToInt()} BPM", activity = "Beatmatching Deck ${standby.id.name}") }
            logDecision("Manual sync: Deck ${standby.id.name} → ${active.bpm.roundToInt()} BPM")
        } else {
            _ui.update { it.copy(status = "Cannot sync", activity = "Beat grids not available for both decks") }
        }
    }

    fun applySuggestion() {
        val st = controller.state.value
        val (active, standby) = activeStandby(st)
        if (standby.mediaId == null) {
            prepareSuggestedNext()
            _ui.update { it.copy(lastAction = "Applied: prepared next track", preview = "") }
            return
        }
        if (active.isPlaying) {
            triggerTransitionNow(st)
            _ui.update { it.copy(lastAction = "Applied: mix started", preview = "") }
        } else {
            ai { controller.togglePlayPause(active.id) }
            _ui.update { it.copy(lastAction = "Applied: playback started", preview = "") }
        }
    }

    fun armMixWindow() {
        val st = controller.state.value
        val (active, standby) = activeStandby(st)
        if (active.mediaId == null || standby.mediaId == null) {
            _ui.update { it.copy(status = "Cannot arm mix", activity = "Load tracks on both decks first", armedAction = "") }
            return
        }
        val msg = "Armed: will mix at next window"
        _ui.update { it.copy(armedAction = msg, lastAction = msg, activity = msg) }
        logDecision(msg)
    }

    fun cancelArmedMix() {
        _ui.update { it.copy(armedAction = "", activity = if (it.mode == DjAiMode.AUTONOMOUS) "Autonomous DJ active" else "Armed mix cancelled") }
        logDecision("Armed mix cancelled")
    }

    private fun ensureLoop() {
        if (loopJob != null) return
        loopJob = scope.launch {
            while (isActive) {
                val st = controller.state.value
                val uiState = _ui.value
                if (uiState.mode != DjAiMode.OFF) {
                    runSafe(st, uiState)
                }
                delay(450)
            }
        }
    }

    private suspend fun runSafe(st: DjConsoleState, uiState: DjAiUiState) {
        try {
            tick(st, uiState)
        } catch (t: Throwable) {
            // recovery: never crash audio; report and continue
            _ui.update { it.copy(status = "Recovery: ${t.message?.take(40) ?: "error"}", activity = "Recovered, continuing") }
        }
    }

    private suspend fun tick(st: DjConsoleState, uiState: DjAiUiState) {
        val (active, standby) = activeStandby(st)
        val next = pickNextTrack(st, active, standby)
        _ui.update { it.copy(nextTrackTitle = next?.title ?: it.nextTrackTitle, nextTrackArtist = next?.artist ?: it.nextTrackArtist) }

        val tr = pendingTransition
        if (tr != null) {
            progressTransition(st, tr)
            return
        }

        if (uiState.mode == DjAiMode.ASSISTANT) {
            maybePrepStandby(st, active, standby, force = false)
            // ARM MIX is a real one-shot here: once armed, the assistant fires the
            // transition at the next good window instead of only changing status text.
            if (uiState.armedAction.isNotBlank() && active.isPlaying && standby.mediaId != null) {
                val rem = remainingMs(active)
                val goodWindow = rem in 1..30_000L || isNearPhraseBoundary(active)
                if (goodWindow) {
                    _ui.update { it.copy(armedAction = "", lastAction = "Armed mix triggered") }
                    logDecision("Armed mix triggered (assistant)")
                    val flavor = flavorFor(uiState)
                    beginTransition(active.id, standby.id, flavor, st)
                    return
                }
            }
            _ui.update {
                it.copy(
                    status = "Assistant ready",
                    activity = if (uiState.armedAction.isNotBlank()) "Armed: waiting for a good mix window" else assistantHint(st, active, standby, next),
                    preview = assistantPreview(st, active, standby, next),
                )
            }
            return
        }

        if (!uiState.running || uiState.mode != DjAiMode.AUTONOMOUS) return

        ensurePlayback(st, active, standby)
        maybePrepStandby(st, active, standby, force = true)
        if (_ui.value.mixtapeMode) parkLoadedDecks(st)
        maybePerformDrums(st, active, standby, uiState)
        maybeScheduleTransition(st, active, standby, uiState)
    }

    private suspend fun ensurePlayback(st: DjConsoleState, active: DeckUiState, standby: DeckUiState) {
        val a = st.deckA
        val b = st.deckB
        if (a.mediaId == null && b.mediaId == null) {
            var queue = st.queueTracks
            if (queue.isEmpty()) {
                _ui.update { it.copy(status = "Autonomous DJ active", activity = "Loading songs for Auto DJ…") }
                val seeded = controller.ensureAutoDjQueueSeeded()
                queue = controller.state.value.queueTracks
                if (seeded <= 0 || queue.isEmpty()) {
                    _ui.update { it.copy(status = "Autonomous DJ active", activity = "Add songs to the queue and AI DJ will mix them automatically") }
                    return
                }
            }
            val first = queue.first()
            _ui.update { it.copy(activity = "Selecting opening track: ${first.title}") }
            ai { controller.loadQueueIndexToDeck(first.index, DeckId.A) }
            rememberTrack(first.mediaId)
            ai { controller.setCrossfader(-1f) }
            if (_ui.value.mixtapeMode) parkAtHook(DeckId.A, force = true)
            // Start playback immediately so autonomous mode actually "runs the machine".
            val fresh = controller.state.value
            val deckA = fresh.deckA
            if (deckA.mediaId != null && !deckA.isPlaying) ai { controller.togglePlayPause(DeckId.A) }
            _ui.update { it.copy(activity = "Playing ${first.title} on Deck A") }
            // Prepare a second track right away for the first auto-mix.
            val after = controller.state.value
            val (a2, s2) = activeStandby(after)
            maybePrepStandby(after, a2, s2, force = true)
            return
        }
        // Recover if a deck ended (autonomous only; manual pause would have triggered override).
        val endedActive = active.mediaId != null && !active.isPlaying && active.durationMs > 0L && active.positionMs >= active.durationMs - 1500L
        if (endedActive) {
            _ui.update { it.copy(activity = "Track ended on Deck ${active.id.name}, recovering...") }
            if (standby.mediaId != null) {
                if (!standby.isPlaying) ai { controller.togglePlayPause(standby.id) }
                ai { controller.setCrossfader(if (standby.id == DeckId.A) -1f else 1f) }
                logDecision("Recovered: continued on Deck ${standby.id.name}")
                maybePrepStandby(controller.state.value, standby, active, force = true)
            } else {
                prepareNext(st)
                val fresh = controller.state.value
                val (a2, s2) = activeStandby(fresh)
                if (s2.mediaId != null && !s2.isPlaying) ai { controller.togglePlayPause(s2.id) }
                logDecision("Recovered: loaded next track")
            }
            return
        }
        if (a.mediaId != null && !a.isPlaying && !b.isPlaying) {
            ai { controller.togglePlayPause(DeckId.A) }
            ai { controller.setCrossfader(-1f) }
            rememberTrack(a.mediaId)
            _ui.update { it.copy(activity = "Playing Deck A") }
            return
        }
        if (b.mediaId != null && !a.isPlaying && !b.isPlaying) {
            ai { controller.togglePlayPause(DeckId.B) }
            ai { controller.setCrossfader(1f) }
            rememberTrack(b.mediaId)
            _ui.update { it.copy(activity = "Playing Deck B") }
        }
    }

    private fun maybePrepStandby(st: DjConsoleState, active: DeckUiState, standby: DeckUiState, force: Boolean) {
        val rem = remainingMs(active)
        val next = pickNextTrack(st, active, standby) ?: return
        if (next.mediaId == standby.mediaId || next.mediaId == lastPrepMediaId) return
        // In mixtape mode the hook window is short, so replace a stale standby deck early
        // instead of waiting for the last 75 seconds of the active track.
        val staleStandby = _ui.value.mixtapeMode && standby.mediaId != null && rem < 150_000L
        val shouldPrep = standby.mediaId == null || (active.isPlaying && (rem in 1..75_000 || staleStandby)) || (force && standby.mediaId == null)
        if (!shouldPrep) return
        _ui.update { it.copy(activity = "Preparing Deck ${standby.id.name}: ${next.title}") }
        ai { controller.loadQueueIndexToDeck(next.index, standby.id) }
        lastPrepMediaId = next.mediaId
        rememberTrack(next.mediaId)
        if (_ui.value.mixtapeMode) parkAtHook(standby.id, force = true, announce = false)
        if (active.bpm > 0f && next.bpm > 0f) {
            ai { controller.syncBpm(standby.id) }
            _ui.update { it.copy(activity = "Beatmatching Deck ${standby.id.name} to ${active.bpm.roundToInt()} BPM") }
        }
        ai { controller.setEq(standby.id, 0f, 0f, -2f) }
        ai { controller.setFilter(standby.id, 0f) }
        _ui.update { it.copy(nextTrackTitle = next.title, nextTrackArtist = next.artist, lastAction = "Prepared ${next.title} on Deck ${standby.id.name}") }
    }

    private fun maybeScheduleTransition(st: DjConsoleState, active: DeckUiState, standby: DeckUiState, uiState: DjAiUiState) {
        if (!active.isPlaying || standby.mediaId == null) return
        val now = System.currentTimeMillis()
        val minGap = if (uiState.mixtapeMode) 12_000L else 20_000L
        if (now - lastTransitionAtMs < minGap) return
        val rem = remainingMs(active)
        if (rem <= 0L) return

        // Mixtape Auto-Mix: short hook-first segments with beat/phrase-aligned mixouts,
        // modelled after a rapid-fire Amapiano/hype mixtape rather than full-song blends.
        if (uiState.mixtapeMode && uiState.mixtapeSegmentSeconds > 0) {
            val transitionDur = plannedDurationMs(uiState)
            val mixPoint = computeHookMixPointMs(active, transitionDur, uiState.mixtapeSegmentSeconds) ?: return
            val untilMixMs = active.positionMs - mixPoint
            if (untilMixMs < -2_000L) {
                val secs = ((-untilMixMs + 999L) / 1000L).toInt().coerceAtLeast(0)
                _ui.update {
                    it.copy(
                        plannedTransitionSec = secs,
                        activity = "MIXTAPE AUTO-MIX (${uiState.mixtapeSegmentSeconds}s hook) • next mix in ${secs}s",
                    )
                }
                return
            }
            val waitMs = msUntilNextBarBoundary(active)
            if (active.bpm > 0f && waitMs > 450L && rem > transitionDur + waitMs + 1_000L) {
                val secs = ((waitMs + 999L) / 1000L).toInt()
                _ui.update {
                    it.copy(
                        plannedTransitionSec = secs,
                        activity = "MIXTAPE AUTO-MIX • bar-aligned mix in ${secs}s",
                    )
                }
                return
            }
            val flavor = flavorFor(uiState)
            if (uiState.armedAction.isNotBlank()) _ui.update { it.copy(armedAction = "") }
            beginTransition(active.id, standby.id, flavor, st)
            return
        }

        val transitionDur = plannedDurationMs(uiState)
        val mixPoint = computeMixPointMs(active, transitionDur, uiState)

        // show countdown / waiting state
        if (rem > (active.durationMs - mixPoint)) {
            val secs = ((rem - (active.durationMs - mixPoint)) / 1000L).toInt().coerceAtLeast(0)
            val phraseHint = if (active.bpm > 0f) "Waiting for phrase boundary" else "Waiting for mix window"
            val armed = uiState.armedAction.isNotBlank()
            _ui.update { it.copy(plannedTransitionSec = secs, activity = if (armed) "Armed: mixing in ${secs}s" else "$phraseHint • mix in ${secs}s") }
            // not time yet; but if we are within 2s of boundary, trigger
            if (secs > 2) return
        }

        // also allow fallback: if near end and no beat grid, trigger by remaining lead
        val fallbackLead = (10_000 + (uiState.mixingIntensity * 16_000)).toLong()
        val beatAlignedNow = isNearPhraseBoundary(active)
        val timeToGo = rem <= transitionDur + 2000 || (rem <= fallbackLead && (beatAlignedNow || active.bpm <= 0f))
        if (!timeToGo) return

        // Beat clock: with a real grid, don't cut mid-bar. Wait for the next bar boundary,
        // but never so long that the mix would run past the end of the track.
        if (active.bpm > 0f && !beatAlignedNow && rem > transitionDur + 1500L) {
            val waitMs = msUntilNextBarBoundary(active)
            if (waitMs > 600L && rem > transitionDur + waitMs + 1000L) {
                val secs = ((waitMs + 999L) / 1000L).toInt()
                val armed = uiState.armedAction.isNotBlank()
                _ui.update {
                    it.copy(
                        plannedTransitionSec = secs,
                        activity = if (armed) "Armed: mixing at bar boundary in ${secs}s" else "Waiting for bar boundary • mix in ${secs}s",
                    )
                }
                return
            }
        }

        val flavor = chooseFlavor(uiState.personality, uiState.mixingIntensity)
        if (uiState.armedAction.isNotBlank()) {
            _ui.update { it.copy(armedAction = "", lastAction = "Armed mix triggered") }
            logDecision("Armed mix triggered")
        }
        beginTransition(active.id, standby.id, flavor, st)
    }

    private fun beginTransition(from: DeckId, to: DeckId, flavor: TransitionFlavor, st: DjConsoleState) {
        val toDeck = if (to == DeckId.A) st.deckA else st.deckB
        val fromDeck = if (from == DeckId.A) st.deckA else st.deckB
        if (toDeck.mediaId == null) return
        // Claim the transition window immediately so no other path can start a second mix.
        lastTransitionAtMs = System.currentTimeMillis()
        actionGeneration++
        // If incoming track is at start, seek to suggested mix-in (real analysis) for a cleaner entry.
        val mixIn = controller.suggestedMixInMs(to)
        if (mixIn != null && toDeck.positionMs < 3000L && toDeck.durationMs > 0L) {
            ai { controller.seekToFraction(to, (mixIn.toFloat() / toDeck.durationMs.toFloat()).coerceIn(0f, 0.95f)) }
        }
        if (_ui.value.mixtapeMode) parkAtHook(to, announce = false)
        if (!toDeck.isPlaying) ai { controller.togglePlayPause(to) }
        ai { controller.markRecordingTrack(to) }
        if (fromDeck.bpm > 0f && toDeck.bpm > 0f) {
            _ui.update { it.copy(activity = "Beatmatching decks (${fromDeck.bpm.roundToInt()} → ${toDeck.bpm.roundToInt()} BPM)") }
            ai { controller.syncBpm(to) }
        }
        // Mixtape energy arc: slight tempo nudge on the incoming deck + keep master steady.
        if (_ui.value.mixtapeMode) {
            val nudge = mixtapeTempoNudge()
            val ratio = (deck(to).tempoRatio * nudge).coerceIn(0.85f, 1.15f)
            ai { controller.setTempo(to, ratio) }
            _ui.update { it.copy(activity = "Beatmatched + energy arc ${"%.0f".format(mixtapeEnergyArc()*100)}% (tempo x${"%.2f".format(ratio)})") }
        }
        val previousState = controller.state.value
        val previousCurve = previousState.crossfaderCurve
        val previousCrossfader = previousState.crossfader
        ai { controller.setCrossfaderCurve(CrossfaderCurve.EQUAL_POWER) }
        if (from == DeckId.A) ai { controller.setCrossfader(-1f) } else ai { controller.setCrossfader(1f) }
        val dur = plannedDurationMs(_ui.value, flavor)
        pendingTransition = PendingTransition(
            from, to, System.currentTimeMillis(), dur, flavor, previousCurve, previousCrossfader,
            fromDeck.eqLowDb, fromDeck.eqMidDb, fromDeck.eqHighDb, fromDeck.filterPosition,
            toDeck.eqLowDb, toDeck.eqMidDb, toDeck.eqHighDb, toDeck.filterPosition,
        )
        if (_ui.value.mixtapeMode) mixtapeMixCount++
        // Pre-drop riser / hype accent at the start of the handoff (mixtape energy).
        if (_ui.value.mixtapeMode && _ui.value.autoDrums && mixtapeEnergyArc() > 0.62f) {
            val accent = if (mixtapeEnergyArc() > 0.82f) DjSamplePad.AIRHORN else DjSamplePad.RISER
            ai { controller.triggerSample(accent) }
        }
        _ui.update {
            it.copy(
                activity = "MIXTAPE AUTO-MIX ${from.name}→${to.name} (${flavor.label})",
                lastAction = "Transition: ${flavor.label}",
                plannedTransitionSec = 0,
                status = if (it.mixtapeMode) "Mixtape Auto-DJ active" else "Autonomous DJ active",
            )
        }
        logDecision("Transition ${from.name}→${to.name}: ${flavor.label}")
        if (_ui.value.autoEffects) applyTransitionFxStart(to, from, flavor)
    }

    private fun progressTransition(st: DjConsoleState, tr: PendingTransition) {
        val now = System.currentTimeMillis()
        val p = ((now - tr.startAtMs).toFloat() / tr.durationMs.toFloat()).coerceIn(0f, 1f)
        val xf = if (tr.from == DeckId.A) lerp(-1f, 1f, ease(p)) else lerp(1f, -1f, ease(p))
        ai { controller.setCrossfader(xf) }
        _ui.update { it.copy(activity = "Performing transition ${tr.from.name}→${tr.to.name} ${(p * 100).roundToInt()}%") }

        when (tr.flavor) {
            TransitionFlavor.BASS_SWAP, TransitionFlavor.SMOOTH_BLEND -> {
                val outLow = lerp(0f, -10f, p)
                val inLow = lerp(-10f, 0f, p)
                val inHigh = lerp(-4f, 0f, p)
                ai { controller.setEq(tr.from, outLow, 0f, lerp(0f, -2f, p)) }
                ai { controller.setEq(tr.to, inLow, 0f, inHigh) }
            }
            TransitionFlavor.FILTER_SWEEP -> {
                ai { controller.setFilter(tr.from, lerp(0f, 0.85f, p)) }
                ai { controller.setFilter(tr.to, lerp(-0.6f, 0f, p)) }
                _ui.update { it.copy(activity = "Applying filter sweep ${(p * 100).roundToInt()}%") }
            }
            TransitionFlavor.DROP_SWAP, TransitionFlavor.QUICK_CUT -> {
                // Stuttered bass-cut build then drop the incoming deck hard at the switch.
                if (p < 0.45f) {
                    ai { controller.setEq(tr.to, -12f, -2f, -4f) }
                    ai { controller.setFilter(tr.to, lerp(-0.35f, 0f, p / 0.45f)) }
                } else if (p > 0.55f) {
                    ai { controller.setEq(tr.from, -10f, 0f, -2f) }
                    ai { controller.setFilter(tr.from, lerp(0f, 0.25f, (p - 0.55f) / 0.45f)) }
                    ai { controller.setEq(tr.to, 0f, 0f, 0f) }
                }
            }
            TransitionFlavor.ECHO_OUT -> {
                ai { controller.setFilter(tr.from, lerp(0f, 0.55f, p)) }
                ai { controller.setEq(tr.from, lerp(0f, -6f, p), 0f, lerp(0f, -3f, p)) }
                ai { controller.setEq(tr.to, lerp(-6f, 0f, p), 0f, 0f) }
            }
            TransitionFlavor.BACKSPIN -> {
                ai { controller.setEq(tr.from, lerp(0f, -8f, p), 0f, 0f) }
                ai { controller.setEq(tr.to, lerp(-8f, 0f, p), 0f, 0f) }
            }
        }

        if (_ui.value.autoDrums && p > 0.45f && p < 0.55f) maybeDrumHit(force = true)

        if (p >= 1f) {
            finishTransition(tr)
        }
    }

    private fun finishTransition(tr: PendingTransition) {
        ai { controller.setCrossfaderCurve(tr.previousCurve) }
        ai { controller.setCrossfader(if (tr.to == DeckId.A) -1f else 1f) }
        ai { controller.setFilter(tr.from, 0f) }
        ai { controller.setFilter(tr.to, 0f) }
        ai { controller.setEq(tr.from, 0f, 0f, 0f) }
        ai { controller.setEq(tr.to, 0f, 0f, 0f) }
        clearTransitionFx(tr.to, tr.from, tr.flavor)
        val st = controller.state.value
        val fromDeck = if (tr.from == DeckId.A) st.deckA else st.deckB
        if (fromDeck.isPlaying) ai { controller.togglePlayPause(tr.from) }
        lastTransitionAtMs = System.currentTimeMillis()
        pendingTransition = null
        _ui.update { it.copy(activity = "Mix complete on Deck ${tr.to.name}. Preparing next track...", lastAction = "Completed ${tr.flavor.label}") }
        logDecision("Mix complete on Deck ${tr.to.name}")
        val fresh = controller.state.value
        val (active, standby) = activeStandby(fresh)
        // Reset outgoing deck tempo and park incoming deck at its hook for the next segment.
        ai { controller.setTempo(standby.id, 1.0f) }
        if (_ui.value.mixtapeMode) {
            parkAtHook(active.id, force = false)
        }
        maybePrepStandby(fresh, active, standby, force = true)
    }

    private fun enableAiEffect(deckId: DeckId, effect: DjEffectType) {
        if (effect in deck(deckId).activeEffects) return
        ai { controller.toggleEffect(deckId, effect) }
        aiOwnedEffects.getOrPut(deckId) { mutableSetOf() }.add(effect)
    }

    private fun applyTransitionFxStart(incoming: DeckId, outgoing: DeckId, flavor: TransitionFlavor) {
        val fxLevel = _ui.value.effectsIntensity
        ai { controller.setFxDepth(incoming, 0.25f + fxLevel * 0.6f) }
        ai { controller.setFxDepth(outgoing, 0.25f + fxLevel * 0.6f) }
        when (flavor) {
            TransitionFlavor.ECHO_OUT -> {
                enableAiEffect(outgoing, DjEffectType.DELAY)
                enableAiEffect(outgoing, DjEffectType.REVERB)
            }
            TransitionFlavor.FILTER_SWEEP -> {
                enableAiEffect(outgoing, DjEffectType.FLANGER)
                enableAiEffect(incoming, DjEffectType.REVERB)
            }
            TransitionFlavor.BACKSPIN -> ai { controller.triggerBackspin(outgoing) }
            TransitionFlavor.DROP_SWAP -> {
                enableAiEffect(incoming, DjEffectType.REVERB)
                enableAiEffect(outgoing, DjEffectType.BITCRUSH)
            }
            TransitionFlavor.QUICK_CUT -> {
                enableAiEffect(outgoing, DjEffectType.DELAY)
            }
            TransitionFlavor.BASS_SWAP -> {
                enableAiEffect(incoming, DjEffectType.REVERB)
            }
            TransitionFlavor.SMOOTH_BLEND -> {
                enableAiEffect(incoming, DjEffectType.REVERB)
            }
        }
    }

    private fun clearTransitionFx(incoming: DeckId, outgoing: DeckId, flavor: TransitionFlavor) {
        listOf(outgoing, incoming).forEach { id ->
            aiOwnedEffects[id]?.toList()?.forEach { effect ->
                if (effect in deck(id).activeEffects) ai { controller.toggleEffect(id, effect) }
                aiOwnedEffects[id]?.remove(effect)
            }
            if (aiOwnedEffects[id].isNullOrEmpty()) aiOwnedEffects.remove(id)
        }
        // These must stay inside the AI guard: an unguarded filter reset is reported as a
        // user action and would make the DJ hand control back right after its own mix.
        ai { controller.setFilter(outgoing, 0f) }
        ai { controller.setFilter(incoming, 0f) }
    }

    private fun maybePerformDrums(st: DjConsoleState, active: DeckUiState, standby: DeckUiState, uiState: DjAiUiState) {
        if (!uiState.autoDrums || !active.isPlaying) return
        val now = System.currentTimeMillis()
        val bpm = active.bpm.takeIf { it > 0f } ?: 120f
        val beatMs = (60_000f / bpm).toLong().coerceIn(250L, 1000L)
        val barsBetween = when (uiState.personality) {
            DjPersonality.CLUB, DjPersonality.EDM -> 2
            DjPersonality.HIP_HOP, DjPersonality.AFROBEATS, DjPersonality.AFRO_POP, DjPersonality.AMAPIANO -> 2
            DjPersonality.OPEN_FORMAT -> 4
            DjPersonality.LOUNGE -> 8
        }
        val interval = beatMs * 4 * barsBetween
        if (now - lastDrumAtMs < interval) return
        // schedule to next beat boundary when we have a grid
        val delayToBeat = msUntilNextBeat(active, beatMs)
        val pattern = when (uiState.personality) {
            DjPersonality.AFROBEATS -> listOf(DjSamplePad.KICK, DjSamplePad.LASER, DjSamplePad.CLAP)
            DjPersonality.AFRO_POP -> listOf(DjSamplePad.KICK, DjSamplePad.CLAP, DjSamplePad.SWEEP)
            DjPersonality.AMAPIANO -> listOf(DjSamplePad.KICK, DjSamplePad.SNARE, DjSamplePad.LASER)
            DjPersonality.CLUB, DjPersonality.EDM -> listOf(DjSamplePad.KICK, DjSamplePad.SWEEP, DjSamplePad.RISER)
            DjPersonality.HIP_HOP -> listOf(DjSamplePad.KICK, DjSamplePad.SNARE, DjSamplePad.CLAP)
            DjPersonality.LOUNGE -> listOf(DjSamplePad.SWEEP, DjSamplePad.AIRHORN)
            DjPersonality.OPEN_FORMAT -> listOf(DjSamplePad.KICK, DjSamplePad.CLAP)
        }
        lastDrumAtMs = now
        _ui.update { it.copy(activity = "Performing drum fill (${uiState.personality.label})", lastAction = "Drum fill: ${pattern.joinToString { it.label }}") }
        logDecision("Drum fill (${uiState.personality.label})")
        val gen = actionGeneration
        scope.launch {
            if (delayToBeat > 0) delay(delayToBeat)
            pattern.forEachIndexed { i, pad ->
                if (i > 0) delay((beatMs / 2).coerceAtLeast(80L))
                // A queued fill must not play after a mode switch or manual takeover.
                if (gen != actionGeneration) return@forEachIndexed
                if (_ui.value.autoDrums && _ui.value.mode != DjAiMode.OFF) {
                    ai { controller.triggerSample(pad) }
                }
            }
        }
    }

    private fun maybeDrumHit(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastDrumAtMs < 2000) return
        val pad = when (_ui.value.personality) {
            DjPersonality.AMAPIANO -> DjSamplePad.KICK
            DjPersonality.HIP_HOP -> DjSamplePad.HYPE
            DjPersonality.EDM, DjPersonality.CLUB -> DjSamplePad.RISER
            else -> DjSamplePad.HYPE
        }
        ai { controller.triggerSample(pad) }
        lastDrumAtMs = now
    }

    private fun refreshSuggestions(st: DjConsoleState) {
        val (active, standby) = activeStandby(st)
        val next = pickNextTrack(st, active, standby)
        val rem = remainingMs(active)
        val compatible = compatibleNextTracks(st, active, standby)
        val sugg = buildList {
            if (next != null) add("Next: ${next.title} (${formatBpm(next.bpm)} ${next.camelotKey ?: ""})".trim())
            if (compatible.isNotEmpty()) add("Compatible: ${compatible.take(2).joinToString(" / ") { "${it.title} ${it.camelotKey ?: ""}".trim() }}")
            if (active.bpm > 0f && standby.bpm > 0f) {
                val diff = abs(active.bpm - standby.bpm)
                add(if (diff < 2f) "BPM aligned (${active.bpm.roundToInt()}/${standby.bpm.roundToInt()})" else "Sync BPM (diff ${"%.1f".format(diff)})")
            }
            if (active.camelotKey != null && next?.camelotKey != null) {
                val d = harmonicDistance(active.camelotKey, next.camelotKey)
                add(if (d <= 1) "Harmonic match ${active.camelotKey}→${next.camelotKey}" else "Key move ${active.camelotKey}→${next.camelotKey}")
            }
            if (_ui.value.mixtapeMode) {
                add("Energy arc ${"%.0f".format(effectiveEnergyTarget(_ui.value)*100)}% • hook ${_ui.value.mixtapeSegmentSeconds}s")
            }
            if (rem > 0) add("Mix window in ~${(max(0, rem / 1000 - 15)).toInt()}s")
            add("Style: ${_ui.value.personality.label} • ${flavorFor(_ui.value).label}${if (_ui.value.mixtapeMode) " • Mixtape" else ""}")
        }
        _ui.update { it.copy(suggestions = sugg.take(5), compatibleNext = compatible.take(4).map { "${it.title} (${formatBpm(it.bpm)} ${it.camelotKey ?: ""})".trim() }) }
    }

    private fun compatibleNextTracks(st: DjConsoleState, active: DeckUiState, standby: DeckUiState): List<QueueTrackRow> {
        val candidates = st.queueTracks.filter { row -> row.mediaId != active.mediaId && row.mediaId != standby.mediaId }
        val targetBpm = active.bpm.takeIf { it > 0f } ?: return candidates.take(4)
        return candidates.filter { row ->
            val bpmOk = row.bpm <= 0f || abs(row.bpm - targetBpm) <= 8f || abs(row.bpm * 2 - targetBpm) <= 8f || abs(row.bpm / 2 - targetBpm) <= 8f
            val keyOk = !_ui.value.harmonicMatching || active.camelotKey.isNullOrBlank() || row.camelotKey.isNullOrBlank() || harmonicDistance(active.camelotKey, row.camelotKey) <= 2
            bpmOk && keyOk
        }.sortedBy { scoreCandidate(it, targetBpm, active.camelotKey, effectiveEnergyTarget(_ui.value)) }.take(4)
    }

    private fun assistantHint(st: DjConsoleState, active: DeckUiState, standby: DeckUiState, next: QueueTrackRow?): String {
        val rem = remainingMs(active)
        return when {
            active.mediaId == null -> "Load a track on Deck A to begin"
            standby.mediaId == null && next != null -> "Suggestion: load \"${next.title}\" on Deck ${standby.id.name}"
            rem in 1..30_000 && standby.mediaId != null -> "Good mix window now — press MIX NOW when ready"
            standby.mediaId != null -> "Standby ready on Deck ${standby.id.name}. Waiting for your cue"
            else -> "Watching decks and suggesting moves"
        }
    }

    /** A concrete, honest description of what APPLY will do right now. */
    private fun assistantPreview(st: DjConsoleState, active: DeckUiState, standby: DeckUiState, next: QueueTrackRow?): String {
        if (active.mediaId == null) return "APPLY unavailable — load a track on Deck A"
        if (standby.mediaId == null) {
            return next?.let { "APPLY → load ${it.title} on Deck ${standby.id.name}" }
                ?: "APPLY → load the next queue track on Deck ${standby.id.name}"
        }
        val flavor = flavorFor(_ui.value)
        return "APPLY → ${flavor.label} from Deck ${active.id.name} into Deck ${standby.id.name} now"
    }

    private fun buildCommandSuggestion(prompt: String, st: DjConsoleState): String {
        val p = prompt.lowercase()
        return when {
            "start" in p -> "Starting AI DJ"
            "stop" in p -> "Stopping AI DJ"
            "next" in p || "prepare" in p -> "Preparing next compatible track"
            "transition" in p || "mix" in p -> "Triggering a live transition now"
            "energy" in p || "hype" in p -> "Raising energy target"
            "calm" in p -> "Lowering energy target"
            else -> "Command noted: $prompt"
        }
    }

    private fun pickNextTrack(st: DjConsoleState, active: DeckUiState, standby: DeckUiState): QueueTrackRow? {
        val candidates = st.queueTracks.filter { row ->
            row.mediaId != active.mediaId &&
                row.mediaId != standby.mediaId &&
                row.mediaId !in recentMediaIds.takeLast(6)
        }.ifEmpty {
            st.queueTracks.filter { it.mediaId != active.mediaId && it.mediaId != standby.mediaId }
        }
        if (candidates.isEmpty()) return null
        val targetBpm = active.bpm.takeIf { it > 0f } ?: candidates.firstOrNull { it.bpm > 0f }?.bpm ?: 120f
        val targetEnergy = effectiveEnergyTarget(_ui.value)
        val preferred = if (_ui.value.mixtapeMode && mixtapeEnergyArc() > 0.78f) 120f else 116f
        return candidates.minByOrNull { row ->
            val base = scoreCandidate(row, targetBpm, active.camelotKey, targetEnergy)
            // In the hype portion of a mixtape, nudge selection toward faster tracks.
            val hypeBias = if (_ui.value.mixtapeMode && row.bpm > 0f && mixtapeEnergyArc() > 0.75f) {
                -(((row.bpm - preferred) / 20f).coerceIn(-1f, 1f))
            } else 0f
            base + hypeBias
        }
    }

    private fun scoreCandidate(row: QueueTrackRow, targetBpm: Float, activeKey: String?, targetEnergy: Float): Float {
        val bpmScore = if (row.bpm > 0f && targetBpm > 0f) {
            val diff = abs(row.bpm - targetBpm)
            val halfDouble = minOf(abs(row.bpm * 2 - targetBpm), abs(row.bpm / 2 - targetBpm))
            minOf(diff, halfDouble)
        } else 20f
        val keyScore = harmonicDistance(activeKey, row.camelotKey)
        val energyScore = abs(energyFromBpm(row.bpm) - targetEnergy) * 40f
        val recentPenalty = if (row.mediaId in recentMediaIds) 50f else 0f
        val personality = _ui.value.personality
        val afroBias = when (personality) {
            DjPersonality.AFROBEATS, DjPersonality.AFRO_POP, DjPersonality.AMAPIANO -> {
                val text = "${row.title} ${row.artist}".lowercase()
                val afroHint = listOf("afro", "amapiano", "piano", "burna", "wizkid", "davido", "rema", "asake", "tems", "ayra", "fela", "naija", "lagos", "afropop")
                    .any { it in text }
                val bpm = row.bpm
                val bpmHint = when (personality) {
                    DjPersonality.AMAPIANO -> bpm in 100f..118f
                    DjPersonality.AFRO_POP -> bpm in 96f..126f
                    else -> bpm in 95f..128f
                }
                when {
                    afroHint -> -18f
                    bpmHint -> -8f
                    bpm > 0f -> 6f
                    else -> 0f
                }
            }
            else -> 0f
        }
        return bpmScore + keyScore * 10f + energyScore + recentPenalty + afroBias
    }

    private fun harmonicDistance(a: String?, b: String?): Int {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return 3
        if (a == b) return 0
        val na = a.dropLast(1).toIntOrNull() ?: return 3
        val nb = b.dropLast(1).toIntOrNull() ?: return 3
        val ma = a.last(); val mb = b.last()
        if (na == nb) return 1 // relative major/minor
        val diff = minOf(abs(na - nb), 12 - abs(na - nb))
        return if (ma == mb && diff == 1) 1 else diff + 2
    }

    private fun energyFromBpm(bpm: Float): Float = when {
        bpm <= 0f -> 0.5f
        bpm < 95f -> 0.35f
        bpm < 110f -> 0.55f
        bpm < 124f -> 0.72f
        bpm < 135f -> 0.85f
        else -> 0.95f
    }

    /**
     * Once a deck's duration is known (analysis loaded), park it at its hook
     * if it is still sitting at/near 0:00.
     */
    private fun parkLoadedDecks(st: DjConsoleState) {
        if (!_ui.value.mixtapeMode) return
        val (a, b) = activeStandby(st)
        for (d in listOf(a, b)) {
            if (d.mediaId == null) continue
            if (hookAnchors[d.id] != null) continue
            val hook = controller.hookEntryMs(d.id) ?: continue
            hookAnchors[d.id] = hook
            val cur = deck(d.id)
            if (cur.positionMs < hook - 2_000L) ai { controller.seekToMs(d.id, hook) }
        }
    }

    /** Park a deck at its analyzed hook/drop instead of 0:00 for hook-first mixtape playback. */
    private fun parkAtHook(deckId: DeckId, force: Boolean = false, announce: Boolean = true) {
        if (!_ui.value.mixtapeMode) return
        val hook = controller.hookEntryMs(deckId) ?: return
        hookAnchors[deckId] = hook
        val current = deck(deckId)
        if (!force && current.positionMs >= hook - 2_000L && current.positionMs <= hook + 12_000L) return
        ai { controller.seekToMs(deckId, hook) }
        if (announce) _ui.update { it.copy(activity = "Hook-first entry: ${current.title} @ ${hook / 1000}s") }
    }

    /** Beat/phrase-aligned point where the short hook segment should mix out. */
    private fun computeHookMixPointMs(active: DeckUiState, transitionDurMs: Long, winSec: Int): Long? {
        val dur = active.durationMs
        if (dur <= 0L || winSec <= 0) return null
        val anchor = hookAnchors[active.id] ?: controller.hookEntryMs(active.id) ?: 0L
        val end = controller.hookWindowEndMs(active.id, anchor, winSec)
            ?: (anchor + winSec * 1000L).coerceAtMost(dur - 4_000L)
        var mixPoint = end - transitionDurMs
        if (active.bpm > 20f) {
            val barMs = 60_000.0 / active.bpm * 4.0
            val anchorBeat = active.anchorBeatMs.toDouble()
            val bars = ((mixPoint - anchorBeat) / barMs).roundToLong()
            mixPoint = (anchorBeat + bars * barMs).toLong()
        }
        val minPoint = (anchor + 6_000L).coerceAtMost((dur - transitionDurMs - 2_000L).coerceAtLeast(0L))
        val maxPoint = (dur - transitionDurMs - 1_500L).coerceAtLeast(minPoint)
        return mixPoint.coerceIn(minPoint, maxPoint)
    }

    /** Rising energy arc across a mixtape set (steady groove early, hype build late). */
    private fun mixtapeEnergyArc(): Float {
        val elapsedMin = (System.currentTimeMillis() - mixtapeStartedAtMs.coerceAtLeast(1L)) / 60_000f
        return (0.55f + (elapsedMin / 35f) * 0.35f + mixtapeMixCount * 0.012f).coerceIn(0.55f, 0.98f)
    }

    /** Slight tempo ramp across the set (Amapiano ~112 -> hype ~124 feel) for mixtape mode. */
    private fun mixtapeTempoNudge(): Float {
        val arc = mixtapeEnergyArc()
        return (0.99f + (arc - 0.55f) * 0.08f).coerceIn(0.98f, 1.04f)
    }

    private fun effectiveEnergyTarget(uiState: DjAiUiState): Float {
        val arc = mixtapeEnergyArc()
        val preset = when (uiState.energyPreset) {
            EnergyCurvePreset.AUTO -> if (uiState.mixtapeMode) arc else uiState.energyTarget
            EnergyCurvePreset.WARMUP -> 0.45f
            EnergyCurvePreset.BUILD -> ((uiState.energyTarget + arc) / 2f).coerceIn(0.35f, 0.9f)
            EnergyCurvePreset.PEAK -> 0.92f
            EnergyCurvePreset.COOLDOWN -> 0.45f
            EnergyCurvePreset.DETTY_DECEMBER -> arc
        }
        return if (uiState.mode == DjAiMode.AUTONOMOUS) preset.coerceIn(0f, 1f) else uiState.energyTarget
    }

    private fun flavorFor(uiState: DjAiUiState): TransitionFlavor {
        val manual = when (uiState.transitionStyle) {
            TransitionStylePref.AUTO -> null
            TransitionStylePref.SMOOTH_BLEND -> TransitionFlavor.SMOOTH_BLEND
            TransitionStylePref.BASS_SWAP -> TransitionFlavor.BASS_SWAP
            TransitionStylePref.FILTER_SWEEP -> TransitionFlavor.FILTER_SWEEP
            TransitionStylePref.DROP_SWAP -> TransitionFlavor.DROP_SWAP
            TransitionStylePref.QUICK_CUT -> TransitionFlavor.QUICK_CUT
            TransitionStylePref.ECHO_OUT -> TransitionFlavor.ECHO_OUT
            TransitionStylePref.BACKSPIN -> TransitionFlavor.BACKSPIN
        }
        return manual ?: if (uiState.mixtapeMode) chooseMixtapeFlavor(uiState) else chooseFlavor(uiState.personality, uiState.mixingIntensity)
    }

    /** Rotates bass swaps, quick cuts, echo outs and drop swaps to mirror a live mixtape. */
    private fun chooseMixtapeFlavor(uiState: DjAiUiState): TransitionFlavor {
        val arc = mixtapeEnergyArc()
        val pattern = when (uiState.personality) {
            DjPersonality.AMAPIANO, DjPersonality.AFROBEATS -> listOf(
                TransitionFlavor.BASS_SWAP, TransitionFlavor.QUICK_CUT, TransitionFlavor.ECHO_OUT,
                TransitionFlavor.DROP_SWAP, TransitionFlavor.BASS_SWAP, TransitionFlavor.FILTER_SWEEP,
                TransitionFlavor.QUICK_CUT, TransitionFlavor.DROP_SWAP,
            )
            DjPersonality.HIP_HOP, DjPersonality.CLUB, DjPersonality.EDM -> listOf(
                TransitionFlavor.BASS_SWAP, TransitionFlavor.FILTER_SWEEP, TransitionFlavor.DROP_SWAP,
                TransitionFlavor.QUICK_CUT, TransitionFlavor.ECHO_OUT,
            )
            else -> listOf(
                TransitionFlavor.BASS_SWAP, TransitionFlavor.SMOOTH_BLEND, TransitionFlavor.FILTER_SWEEP,
                TransitionFlavor.QUICK_CUT, TransitionFlavor.DROP_SWAP,
            )
        }
        val idx = mixtapeMixCount % pattern.size
        val base = pattern[idx]
        return when {
            arc > 0.84f && idx % 2 == 0 -> TransitionFlavor.DROP_SWAP
            arc > 0.75f && base == TransitionFlavor.ECHO_OUT -> TransitionFlavor.DROP_SWAP
            uiState.mixingIntensity < 0.25f && base == TransitionFlavor.QUICK_CUT -> TransitionFlavor.SMOOTH_BLEND
            else -> base
        }
    }

    private fun chooseFlavor(p: DjPersonality, intensity: Float): TransitionFlavor {
        return when (p) {
            DjPersonality.AFROBEATS -> if (intensity > 0.7f) TransitionFlavor.DROP_SWAP else TransitionFlavor.BASS_SWAP
            DjPersonality.AFRO_POP -> if (intensity > 0.6f) TransitionFlavor.FILTER_SWEEP else TransitionFlavor.SMOOTH_BLEND
            DjPersonality.AMAPIANO -> if (intensity > 0.65f) TransitionFlavor.ECHO_OUT else TransitionFlavor.BASS_SWAP
            DjPersonality.CLUB -> if (intensity > 0.6f) TransitionFlavor.FILTER_SWEEP else TransitionFlavor.SMOOTH_BLEND
            DjPersonality.EDM -> if (intensity > 0.65f) TransitionFlavor.DROP_SWAP else TransitionFlavor.ECHO_OUT
            DjPersonality.HIP_HOP -> if (intensity > 0.5f) TransitionFlavor.BACKSPIN else TransitionFlavor.QUICK_CUT
            DjPersonality.LOUNGE -> TransitionFlavor.SMOOTH_BLEND
            DjPersonality.OPEN_FORMAT -> when {
                intensity > 0.75f -> TransitionFlavor.FILTER_SWEEP
                intensity > 0.45f -> TransitionFlavor.BASS_SWAP
                else -> TransitionFlavor.SMOOTH_BLEND
            }
        }
    }

    private fun plannedDurationMs(uiState: DjAiUiState, flavor: TransitionFlavor = chooseFlavor(uiState.personality, uiState.mixingIntensity)): Long {
        val base = if (uiState.transitionStyle != TransitionStylePref.AUTO) {
            (uiState.transitionLengthSec * 1000L).coerceIn(2_000L, 24_000L)
        } else when (flavor) {
            TransitionFlavor.QUICK_CUT -> 1200L
            TransitionFlavor.BACKSPIN -> 1800L
            TransitionFlavor.DROP_SWAP -> 2500L
            TransitionFlavor.ECHO_OUT -> 7000L
            TransitionFlavor.FILTER_SWEEP -> 9000L
            TransitionFlavor.BASS_SWAP -> 8000L
            TransitionFlavor.SMOOTH_BLEND -> 10000L
        }
        val mixtapeScale = if (uiState.mixtapeMode && uiState.transitionStyle == TransitionStylePref.AUTO) 0.75f else 1f
        return (base * (0.8f + uiState.mixingIntensity * 0.6f) * mixtapeScale).toLong().coerceAtLeast(1_000L)
    }

    private fun computeMixPointMs(active: DeckUiState, transitionDurMs: Long, uiState: DjAiUiState): Long {
        val dur = active.durationMs
        if (dur <= 0L) return 0L
        // Prefer analyzed mix-out point when available (real track analysis), then align to phrase.
        val suggestedOut = controller.suggestedMixOutMs(active.id)?.takeIf { it in (dur / 4)..(dur - 3000L) }
        val bpm = active.bpm
        val anchor = active.anchorBeatMs.toLong()
        if (bpm <= 0f) {
            val base = suggestedOut ?: (dur - transitionDurMs - 8000L)
            return base.coerceAtLeast(dur / 2).coerceAtMost((dur - transitionDurMs - 1500L).coerceAtLeast(dur / 2))
        }
        val beatMs = 60_000.0 / bpm
        val bars = when {
            uiState.personality == DjPersonality.HIP_HOP -> 4
            uiState.mixingIntensity > 0.7f -> 8
            else -> 16
        }
        val phraseMs = beatMs * 4.0 * bars
        val desiredStart = (suggestedOut ?: (dur - transitionDurMs - 6000L)).coerceAtLeast((dur * 0.55f).toLong())
        // quantize desiredStart to phrase boundary relative to anchor
        val phrasesFromAnchor = ((desiredStart - anchor) / phraseMs).roundToLong()
        var candidate = anchor + (phrasesFromAnchor * phraseMs).toLong()
        if (candidate + transitionDurMs > dur - 2000L) candidate -= phraseMs.toLong()
        if (candidate < dur * 0.45f) candidate += phraseMs.toLong()
        return candidate.coerceIn((dur * 0.4f).toLong(), (dur - transitionDurMs - 1500L).coerceAtLeast((dur * 0.5f).toLong()))
    }

    private fun isNearPhraseBoundary(deck: DeckUiState): Boolean {
        val bpm = deck.bpm
        if (bpm <= 0f) return true
        val beatMs = 60_000.0 / bpm
        val phraseMs = beatMs * 4.0 * 8.0 // 8-bar phrase
        val anchor = deck.anchorBeatMs.toDouble()
        val pos = deck.positionMs.toDouble()
        val dist = ((pos - anchor) % phraseMs + phraseMs) % phraseMs
        val toBoundary = minOf(dist, phraseMs - dist)
        return toBoundary < beatMs * 1.5
    }

    private fun msUntilNextBeat(deck: DeckUiState, beatMs: Long): Long {
        val bpm = deck.bpm
        if (bpm <= 0f) return 0L
        val anchor = deck.anchorBeatMs.toDouble()
        val pos = deck.positionMs.toDouble()
        val bMs = 60_000.0 / bpm
        val next = anchor + (kotlin.math.ceil((pos - anchor) / bMs) * bMs)
        val delta = (next - pos).toLong()
        return if (delta < 0L) 0L else delta.coerceAtMost(bMs.toLong())
    }

    /** Milliseconds to the next 4-beat bar boundary on the deck's analyzed grid. */
    private fun msUntilNextBarBoundary(deck: DeckUiState): Long {
        val bpm = deck.bpm
        if (bpm <= 0f) return 0L
        val barMs = (60_000.0 / bpm) * 4.0
        val anchor = deck.anchorBeatMs.toDouble()
        val pos = deck.positionMs.toDouble()
        val next = anchor + (kotlin.math.ceil((pos - anchor) / barMs) * barMs)
        val delta = (next - pos).toLong()
        return if (delta < 0L) 0L else delta.coerceAtMost(barMs.toLong())
    }

    private fun activeStandby(st: DjConsoleState): Pair<DeckUiState, DeckUiState> {
        val a = st.deckA; val b = st.deckB
        return when {
            a.isPlaying && !b.isPlaying -> a to b
            b.isPlaying && !a.isPlaying -> b to a
            a.isPlaying && b.isPlaying -> {
                val ra = remainingMs(a); val rb = remainingMs(b)
                if (ra <= rb) a to b else b to a
            }
            a.mediaId != null && b.mediaId == null -> a to b
            b.mediaId != null && a.mediaId == null -> b to a
            else -> a to b
        }
    }

    private fun deck(id: DeckId): DeckUiState = with(controller.state.value) { if (id == DeckId.A) deckA else deckB }

    private fun remainingMs(d: DeckUiState): Long = (d.durationMs - d.positionMs).coerceAtLeast(0L)

    private fun rememberTrack(mediaId: String?) {
        if (mediaId.isNullOrBlank()) return
        if (recentMediaIds.lastOrNull() == mediaId) return
        recentMediaIds.addLast(mediaId)
        while (recentMediaIds.size > 30) recentMediaIds.removeFirst()
        prefs.edit().putString("recentMediaIds", recentMediaIds.joinToString("|")).apply()
    }

    private fun formatBpm(bpm: Float): String = if (bpm > 0f) "${bpm.roundToInt()} BPM" else ""

    private fun lerp(a: Float, b: Float, p: Float): Float = a + (b - a) * p
    private fun ease(p: Float): Float = (p * p * (3f - 2f * p)).coerceIn(0f, 1f)

    private fun persist() {
        val s = _ui.value
        prefs.edit()
            .putString("mode", s.mode.name)
            .putString("personality", s.personality.name)
            .putFloat("mixingIntensity", s.mixingIntensity)
            .putFloat("effectsIntensity", s.effectsIntensity)
            .putFloat("energyTarget", s.energyTarget)
            .putBoolean("autoDrums", s.autoDrums)
            .putBoolean("autoEffects", s.autoEffects)
            .putBoolean("mixtapeMode", s.mixtapeMode)
            .putInt("mixtapeSegmentSeconds", s.mixtapeSegmentSeconds)
            .putString("history", s.history.joinToString("\u001f"))
            .putString("lastAction", s.lastAction)
            .putString("armedAction", s.armedAction)
            .putString("nextTrackTitle", s.nextTrackTitle ?: "")
            .putString("nextTrackArtist", s.nextTrackArtist ?: "")
            .putLong("lastTransitionAtMs", lastTransitionAtMs)
            .apply()
    }

    private fun loadUiState(): DjAiUiState {
        val mode = runCatching { DjAiMode.valueOf(prefs.getString("mode", DjAiMode.OFF.name)!!) }.getOrDefault(DjAiMode.OFF)
        val personality = runCatching { DjPersonality.valueOf(prefs.getString("personality", DjPersonality.OPEN_FORMAT.name)!!) }.getOrDefault(DjPersonality.OPEN_FORMAT)
        val history = prefs.getString("history", "").orEmpty()
            .split("\u001f").filter { it.isNotBlank() }.take(8)
        val restored = mode != DjAiMode.OFF
        return DjAiUiState(
            mode = mode,
            personality = personality,
            mixingIntensity = prefs.getFloat("mixingIntensity", 0.6f),
            effectsIntensity = prefs.getFloat("effectsIntensity", 0.5f),
            energyTarget = prefs.getFloat("energyTarget", 0.7f),
            autoDrums = prefs.getBoolean("autoDrums", true),
            autoEffects = prefs.getBoolean("autoEffects", true),
            mixtapeMode = prefs.getBoolean("mixtapeMode", true),
            mixtapeSegmentSeconds = prefs.getInt("mixtapeSegmentSeconds", 105),
            history = history,
            lastAction = prefs.getString("lastAction", "").orEmpty(),
            armedAction = prefs.getString("armedAction", "").orEmpty(),
            nextTrackTitle = prefs.getString("nextTrackTitle", "").takeIf { !it.isNullOrBlank() },
            nextTrackArtist = prefs.getString("nextTrackArtist", "").takeIf { !it.isNullOrBlank() },
            transitionStyle = runCatching { TransitionStylePref.valueOf(prefs.getString("transitionStyle", TransitionStylePref.AUTO.name)!!) }.getOrDefault(TransitionStylePref.AUTO),
            transitionLengthSec = prefs.getInt("transitionLengthSec", 10),
            energyPreset = runCatching { EnergyCurvePreset.valueOf(prefs.getString("energyPreset", EnergyCurvePreset.DETTY_DECEMBER.name)!!) }.getOrDefault(EnergyCurvePreset.DETTY_DECEMBER),
            autoLeveling = prefs.getBoolean("autoLeveling", true),
            harmonicMatching = prefs.getBoolean("harmonicMatching", true),
            preCuePreview = prefs.getBoolean("preCuePreview", true),
            // Audio is never auto-resumed on process restart; the user resumes explicitly.
            status = if (restored) "Session restored — resume when ready" else "AI DJ idle",
            activity = if (restored) "Previous session restored. Decks and playback are unchanged." else "",
        )
    }

    private fun persist() {
        val s = _ui.value
        prefs.edit()
            .putInt("mode", s.mode.ordinal)
            .putInt("personality", s.personality.ordinal)
            .putFloat("mixingIntensity", s.mixingIntensity)
            .putFloat("effectsIntensity", s.effectsIntensity)
            .putFloat("energyTarget", s.energyTarget)
            .putBoolean("autoDrums", s.autoDrums)
            .putBoolean("autoEffects", s.autoEffects)
            .putBoolean("mixtapeMode", s.mixtapeMode)
            .putInt("mixtapeSegmentSeconds", s.mixtapeSegmentSeconds)
            .putString("transitionStyle", s.transitionStyle.name)
            .putInt("transitionLengthSec", s.transitionLengthSec)
            .putString("energyPreset", s.energyPreset.name)
            .putBoolean("autoLeveling", s.autoLeveling)
            .putBoolean("harmonicMatching", s.harmonicMatching)
            .putBoolean("preCuePreview", s.preCuePreview)
            .putString("lastAction", s.lastAction)
            .putString("armedAction", s.armedAction)
            .putString("nextTrackTitle", s.nextTrackTitle)
            .putString("nextTrackArtist", s.nextTrackArtist)
            .putString("history", s.history.take(8).joinToString("\u001f"))
            .putLong("lastTransitionAtMs", lastTransitionAtMs)
            .putString("recentMediaIds", recentMediaIds.takeLast(30).joinToString("|"))
            .apply()
    }

    private fun logDecision(message: String) {
        _ui.update { it.copy(history = (listOf(message) + it.history).take(8)) }
    }
}
