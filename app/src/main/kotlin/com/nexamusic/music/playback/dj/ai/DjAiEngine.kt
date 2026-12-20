package com.nexamusic.music.playback.dj.ai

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

/**
 * Real autonomous/assistant DJ brain layered on top of DjRemixDeckController.
 * It drives the actual decks/crossfader/EQ/FX/sampler (no UI-only simulation).
 */
class DjAiEngine(
    private val scope: CoroutineScope,
    private val controller: DjRemixDeckController,
) {
    private val _ui = MutableStateFlow(DjAiUiState())
    val ui: StateFlow<DjAiUiState> = _ui.asStateFlow()

    private var loopJob: Job? = null
    private var observeJob: Job? = null
    private var lastTransitionAtMs: Long = 0L
    private var lastDrumAtMs: Long = 0L
    private var lastPrepMediaId: String? = null
    private var pendingTransition: PendingTransition? = null

    private data class PendingTransition(
        val from: DeckId,
        val to: DeckId,
        val startAtMs: Long,
        val durationMs: Long,
        val flavor: TransitionFlavor,
    )

    fun startObserving() {
        if (observeJob != null) return
        observeJob = scope.launch {
            controller.state.collectLatest { st ->
                // keep suggestions fresh in assistant/auto mode
                if (_ui.value.mode != DjAiMode.OFF) {
                    refreshSuggestions(st)
                }
            }
        }
    }

    fun setMode(mode: DjAiMode) {
        val wasRunning = _ui.value.running
        _ui.update { it.copy(mode = mode, running = mode == DjAiMode.AUTONOMOUS && wasRunning) }
        if (mode == DjAiMode.OFF) stop("AI DJ turned off")
        if (mode == DjAiMode.ASSISTANT) {
            _ui.update { it.copy(running = false, status = "Assistant ready", activity = "Watching decks and suggesting moves") }
            ensureLoop() // assistant also runs light prep loop
        }
        if (mode == DjAiMode.AUTONOMOUS) {
            startAutonomous()
        }
    }

    fun startAutonomous() {
        _ui.update { it.copy(mode = DjAiMode.AUTONOMOUS, running = true, status = "Autonomous DJ active", activity = "Analyzing decks") }
        lastTransitionAtMs = 0L
        ensureLoop()
    }

    fun startAssistant() {
        _ui.update { it.copy(mode = DjAiMode.ASSISTANT, running = false, status = "Assistant ready", activity = "Waiting for your move") }
        ensureLoop()
    }

    fun stop(reason: String = "AI DJ stopped") {
        loopJob?.cancel(); loopJob = null
        pendingTransition = null
        _ui.update { it.copy(running = false, status = reason, activity = "", plannedTransitionSec = null) }
    }

    fun takeManualControl() {
        // immediate: stop issuing commands and cancel pending transition, preserve audio
        pendingTransition = null
        _ui.update { it.copy(mode = DjAiMode.ASSISTANT, running = false, status = "Manual control", activity = "You are in control; AI standing by") }
    }

    fun setPersonality(p: DjPersonality) { _ui.update { it.copy(personality = p, lastAction = "Personality: ${p.label}") } }
    fun setMixingIntensity(v: Float) { _ui.update { it.copy(mixingIntensity = v.coerceIn(0f,1f)) } }
    fun setEffectsIntensity(v: Float) { _ui.update { it.copy(effectsIntensity = v.coerceIn(0f,1f)) } }
    fun setEnergyTarget(v: Float) { _ui.update { it.copy(energyTarget = v.coerceIn(0f,1f)) } }
    fun setAutoDrums(v: Boolean) { _ui.update { it.copy(autoDrums = v) } }
    fun setAutoEffects(v: Boolean) { _ui.update { it.copy(autoEffects = v) } }

    fun requestSuggestion(prompt: String) {
        val st = controller.state.value
        val suggestion = buildCommandSuggestion(prompt, st)
        _ui.update { it.copy(lastAction = suggestion, suggestions = (listOf(suggestion) + it.suggestions).take(6)) }
        // lightweight command handling (safe/local)
        val p = prompt.lowercase()
        when {
            "start" in p && "auto" in p -> startAutonomous()
            "assistant" in p -> startAssistant()
            "stop" in p -> stop("Stopped by command")
            "manual" in p || "take control" in p -> takeManualControl()
            "afrobeats" in p -> setPersonality(DjPersonality.AFROBEATS)
            "amapiano" in p -> setPersonality(DjPersonality.AFROBEATS)
            "club" in p -> setPersonality(DjPersonality.CLUB)
            "edm" in p -> setPersonality(DjPersonality.EDM)
            "hip" in p -> setPersonality(DjPersonality.HIP_HOP)
            "lounge" in p -> setPersonality(DjPersonality.LOUNGE)
            "open" in p -> setPersonality(DjPersonality.OPEN_FORMAT)
            "more energy" in p || "hype" in p -> setEnergyTarget((_ui.value.energyTarget + 0.15f).coerceAtMost(1f))
            "calm" in p || "less energy" in p -> setEnergyTarget((_ui.value.energyTarget - 0.15f).coerceAtLeast(0.2f))
            "transition" in p || "mix now" in p -> triggerTransitionNow(st)
            "prepare" in p || "next" in p -> prepareNext(st)
            "drum" in p -> { setAutoDrums(true); _ui.update { it.copy(lastAction = "Auto drums enabled") } }
        }
    }

    fun prepareNext(st: DjConsoleState = controller.state.value) {
        val (active, standby) = activeStandby(st)
        val next = pickNextTrack(st, active, standby)
        if (next != null) {
            controller.loadQueueIndexToDeck(next.index, standby.id)
            lastPrepMediaId = next.mediaId
            _ui.update { it.copy(nextTrackTitle = next.title, nextTrackArtist = next.artist, lastAction = "Prepared ${next.title} on Deck ${standby.id.name}") }
        } else {
            // fallback: let controller pick next
            controller.loadNextFromQueue(standby.id)
            _ui.update { it.copy(lastAction = "Prepared next queue track on Deck ${standby.id.name}") }
        }
    }

    fun triggerTransitionNow(st: DjConsoleState = controller.state.value) {
        if (pendingTransition != null) return
        val (active, standby) = activeStandby(st)
        if (standby.mediaId == null) prepareNext(st)
        val flavor = chooseFlavor(_ui.value.personality, _ui.value.mixingIntensity)
        beginTransition(active.id, standby.id, flavor, st)
    }

    private fun ensureLoop() {
        if (loopJob != null) return
        loopJob = scope.launch {
            while (isActive) {
                val st = controller.state.value
                val ui = _ui.value
                if (ui.mode != DjAiMode.OFF) {
                    tick(st, ui)
                }
                delay(450)
            }
        }
    }

    private fun tick(st: DjConsoleState, ui: DjAiUiState) {
        // always keep suggestion/next track info updated
        val (active, standby) = activeStandby(st)
        val next = pickNextTrack(st, active, standby)
        _ui.update { it.copy(nextTrackTitle = next?.title ?: it.nextTrackTitle, nextTrackArtist = next?.artist ?: it.nextTrackArtist) }

        // handle in-flight transition
        val tr = pendingTransition
        if (tr != null) {
            progressTransition(st, tr)
            return
        }

        if (ui.mode == DjAiMode.ASSISTANT) {
            // assistant: prep standby, keep suggestions, no forced transitions
            maybePrepStandby(st, active, standby, force = false)
            return
        }

        if (!ui.running || ui.mode != DjAiMode.AUTONOMOUS) return

        // autonomous: ensure something is playing
        ensurePlayback(st, active, standby)
        maybePrepStandby(st, active, standby, force = true)
        maybePerformDrums(st, active, standby, ui)
        maybeScheduleTransition(st, active, standby, ui)
    }

    private fun ensurePlayback(st: DjConsoleState, active: DeckUiState, standby: DeckUiState) {
        val a = st.deckA
        val b = st.deckB
        if (a.mediaId == null && b.mediaId == null) {
            if (st.queueTracks.isNotEmpty()) {
                controller.loadQueueIndexToDeck(st.queueTracks.first().index, DeckId.A)
                _ui.update { it.copy(activity = "Loaded opening track on Deck A") }
            }
            return
        }
        if (a.mediaId != null && !a.isPlaying && !b.isPlaying) {
            controller.togglePlayPause(DeckId.A)
            controller.setCrossfader(-1f)
            _ui.update { it.copy(activity = "Starting Deck A") }
            return
        }
        if (b.mediaId != null && !a.isPlaying && !b.isPlaying) {
            controller.togglePlayPause(DeckId.B)
            controller.setCrossfader(1f)
            _ui.update { it.copy(activity = "Starting Deck B") }
        }
    }

    private fun maybePrepStandby(st: DjConsoleState, active: DeckUiState, standby: DeckUiState, force: Boolean) {
        val shouldPrep = standby.mediaId == null || (active.isPlaying && remainingMs(active) in 1..60_000)
        if (!shouldPrep) return
        val next = pickNextTrack(st, active, standby) ?: return
        if (next.mediaId == standby.mediaId || next.mediaId == lastPrepMediaId) return
        controller.loadQueueIndexToDeck(next.index, standby.id)
        lastPrepMediaId = next.mediaId
        // align tempo/key for smoother mix
        if (active.bpm > 0f && standby.bpm > 0f) {
            controller.syncBpm(standby.id)
        }
        controller.setEq(standby.id, 0f, 0f, -2f) // slight HF rolloff before entry
        _ui.update { it.copy(nextTrackTitle = next.title, nextTrackArtist = next.artist, activity = "Prepared ${next.title} on Deck ${standby.id.name}", lastAction = "Prepared next track") }
    }

    private fun maybeScheduleTransition(st: DjConsoleState, active: DeckUiState, standby: DeckUiState, ui: DjAiUiState) {
        if (!active.isPlaying || standby.mediaId == null) return
        val now = System.currentTimeMillis()
        if (now - lastTransitionAtMs < 20_000) return // don't thrash
        val rem = remainingMs(active)
        val lead = (8_000 + (ui.mixingIntensity * 18_000)).toLong() // 8-26s before end
        if (rem <= 0 || rem > lead) {
            _ui.update { it.copy(plannedTransitionSec = if (rem > 0) ((rem - lead) / 1000).toInt().coerceAtLeast(0) else null) }
            return
        }
        val flavor = chooseFlavor(ui.personality, ui.mixingIntensity)
        beginTransition(active.id, standby.id, flavor, st)
    }

    private fun beginTransition(from: DeckId, to: DeckId, flavor: TransitionFlavor, st: DjConsoleState) {
        val toDeck = if (to == DeckId.A) st.deckA else st.deckB
        val fromDeck = if (from == DeckId.A) st.deckA else st.deckB
        if (toDeck.mediaId == null) return
        // make sure incoming is playing and synced
        if (!toDeck.isPlaying) controller.togglePlayPause(to)
        if (fromDeck.bpm > 0f && toDeck.bpm > 0f) controller.syncBpm(to)
        controller.setCrossfaderCurve(CrossfaderCurve.EQUAL_POWER)
        // set starting side
        if (from == DeckId.A) controller.setCrossfader(-1f) else controller.setCrossfader(1f)
        val dur = when (flavor) {
            TransitionFlavor.QUICK_CUT -> 1200L
            TransitionFlavor.BACKSPIN -> 1800L
            TransitionFlavor.DROP_SWAP -> 2500L
            TransitionFlavor.ECHO_OUT -> 7000L
            TransitionFlavor.FILTER_SWEEP -> 9000L
            TransitionFlavor.BASS_SWAP -> 8000L
            TransitionFlavor.SMOOTH_BLEND -> 10000L
        }
        pendingTransition = PendingTransition(from, to, System.currentTimeMillis(), dur, flavor)
        _ui.update { it.copy(activity = "Transitioning ${from.name}→${to.name} (${flavor.label})", lastAction = "Transition: ${flavor.label}", plannedTransitionSec = 0) }
        // prep FX
        if (_ui.value.autoEffects) applyTransitionFxStart(to, from, flavor)
    }

    private fun progressTransition(st: DjConsoleState, tr: PendingTransition) {
        val now = System.currentTimeMillis()
        val p = ((now - tr.startAtMs).toFloat() / tr.durationMs.toFloat()).coerceIn(0f, 1f)
        // crossfader move
        val xf = if (tr.from == DeckId.A) lerp(-1f, 1f, ease(p)) else lerp(1f, -1f, ease(p))
        controller.setCrossfader(xf)

        // bass swap / filter sweep feel via EQ
        when (tr.flavor) {
            TransitionFlavor.BASS_SWAP, TransitionFlavor.SMOOTH_BLEND -> {
                val outLow = lerp(0f, -10f, p)
                val inLow = lerp(-10f, 0f, p)
                val inHigh = lerp(-4f, 0f, p)
                controller.setEq(tr.from, outLow, 0f, lerp(0f, -2f, p))
                controller.setEq(tr.to, inLow, 0f, inHigh)
            }
            TransitionFlavor.FILTER_SWEEP -> {
                controller.setFilter(tr.from, lerp(0f, 0.85f, p))
                controller.setFilter(tr.to, lerp(-0.6f, 0f, p))
            }
            TransitionFlavor.DROP_SWAP, TransitionFlavor.QUICK_CUT -> {
                // quick swap, minimal EQ ride
                if (p > 0.5f) controller.setEq(tr.from, -8f, 0f, 0f) else controller.setEq(tr.to, -8f, 0f, 0f)
            }
            else -> {}
        }

        // optional drum hit near midpoint
        if (_ui.value.autoDrums && p > 0.45f && p < 0.55f) maybeDrumHit(force = true)

        if (p >= 1f) {
            finishTransition(tr)
        }
    }

    private fun finishTransition(tr: PendingTransition) {
        // park crossfader on incoming deck
        controller.setCrossfader(if (tr.to == DeckId.A) -1f else 1f)
        // reset outgoing FX/EQ gently
        controller.setFilter(tr.from, 0f)
        controller.setEq(tr.from, 0f, 0f, 0f)
        controller.setEq(tr.to, 0f, 0f, 0f)
        clearTransitionFx(tr.to, tr.from, tr.flavor)
        // stop outgoing deck to free headroom
        val st = controller.state.value
        val fromDeck = if (tr.from == DeckId.A) st.deckA else st.deckB
        if (fromDeck.isPlaying) controller.togglePlayPause(tr.from)
        _ui.update { it.copy(activity = "Mix complete on Deck ${tr.to.name}", lastAction = "Completed ${tr.flavor.label}") }
        lastTransitionAtMs = System.currentTimeMillis()
        pendingTransition = null
        // prepare next after transition
        val fresh = controller.state.value
        val (active, standby) = activeStandby(fresh)
        maybePrepStandby(fresh, active, standby, force = true)
    }

    private fun applyTransitionFxStart(incoming: DeckId, outgoing: DeckId, flavor: TransitionFlavor) {
        val fxLevel = _ui.value.effectsIntensity
        controller.setFxDepth(incoming, 0.25f + fxLevel * 0.6f)
        controller.setFxDepth(outgoing, 0.25f + fxLevel * 0.6f)
        when (flavor) {
            TransitionFlavor.ECHO_OUT -> controller.toggleEffect(outgoing, DjEffectType.DELAY)
            TransitionFlavor.FILTER_SWEEP -> controller.toggleEffect(outgoing, DjEffectType.FLANGER)
            TransitionFlavor.BACKSPIN -> { /* backspin is triggered as action */ controller.triggerBackspin(outgoing) }
            TransitionFlavor.DROP_SWAP -> controller.toggleEffect(incoming, DjEffectType.REVERB)
            else -> {}
        }
    }

    private fun clearTransitionFx(incoming: DeckId, outgoing: DeckId, flavor: TransitionFlavor) {
        val st = controller.state.value
        val outDeck = if (outgoing == DeckId.A) st.deckA else st.deckB
        val inDeck = if (incoming == DeckId.A) st.deckA else st.deckB
        if (DjEffectType.DELAY in outDeck.activeEffects) controller.toggleEffect(outgoing, DjEffectType.DELAY)
        if (DjEffectType.FLANGER in outDeck.activeEffects) controller.toggleEffect(outgoing, DjEffectType.FLANGER)
        if (DjEffectType.REVERB in inDeck.activeEffects) controller.toggleEffect(incoming, DjEffectType.REVERB)
        controller.setFilter(outgoing, 0f)
    }

    private fun maybePerformDrums(st: DjConsoleState, active: DeckUiState, standby: DeckUiState, ui: DjAiUiState) {
        if (!ui.autoDrums || !active.isPlaying) return
        val now = System.currentTimeMillis()
        val bpm = active.bpm.takeIf { it > 0f } ?: 120f
        val beatMs = (60_000f / bpm).toLong().coerceIn(250L, 1000L)
        val barsBetween = when (ui.personality) {
            DjPersonality.CLUB, DjPersonality.EDM -> 2
            DjPersonality.HIP_HOP, DjPersonality.AFROBEATS -> 2
            DjPersonality.OPEN_FORMAT -> 4
            DjPersonality.LOUNGE -> 8
        }
        val interval = beatMs * 4 * barsBetween
        if (now - lastDrumAtMs < interval) return
        // trigger a small real-audio fill on the sampler
        val pattern = when (ui.personality) {
            DjPersonality.AFROBEATS -> listOf(DjSamplePad.KICK, DjSamplePad.SHAKER, DjSamplePad.CLAP)
            DjPersonality.CLUB, DjPersonality.EDM -> listOf(DjSamplePad.KICK, DjSamplePad.OPEN_HAT, DjSamplePad.RISER)
            DjPersonality.HIP_HOP -> listOf(DjSamplePad.KICK, DjSamplePad.SNARE, DjSamplePad.CLOSED_HAT)
            DjPersonality.LOUNGE -> listOf(DjSamplePad.SHAKER, DjSamplePad.CLOSED_HAT)
            DjPersonality.OPEN_FORMAT -> listOf(DjSamplePad.KICK, DjSamplePad.CLAP)
        }
        // schedule hits using coroutine delays (ms-level, tied to bpm) -> real sampler audio
        scope.launch {
            pattern.forEachIndexed { i, pad ->
                delay((i * (beatMs / 2)).coerceAtLeast(80L))
                controller.triggerSample(pad)
            }
        }
        lastDrumAtMs = now
        _ui.update { it.copy(activity = "Drum fill (${ui.personality.label})", lastAction = "Drum fill: ${pattern.joinToString { it.label }}") }
    }

    private fun maybeDrumHit(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastDrumAtMs < 2000) return
        controller.triggerSample(DjSamplePad.CRASH)
        lastDrumAtMs = now
    }

    private fun refreshSuggestions(st: DjConsoleState) {
        val (active, standby) = activeStandby(st)
        val next = pickNextTrack(st, active, standby)
        val rem = remainingMs(active)
        val sugg = buildList {
            if (next != null) add("Next: ${next.title} (${next.bpm.roundToInt()} BPM ${next.camelotKey ?: ""})")
            if (active.bpm > 0f && standby.bpm > 0f) {
                val diff = abs(active.bpm - standby.bpm)
                add(if (diff < 2f) "BPMs aligned (${active.bpm.roundToInt()}/${standby.bpm.roundToInt()})" else "Sync BPM (diff ${"%.1f".format(diff)})")
            }
            if (rem > 0) add("Mix window in ~${(max(0, rem/1000 - 15)).toInt()}s")
            add("Style: ${_ui.value.personality.label} • ${chooseFlavor(_ui.value.personality, _ui.value.mixingIntensity).label}")
        }
        _ui.update { it.copy(suggestions = sugg.take(5)) }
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
        val candidates = st.queueTracks.filter { it.mediaId != active.mediaId && it.mediaId != standby.mediaId }
        if (candidates.isEmpty()) return null
        val targetBpm = active.bpm.takeIf { it > 0f } ?: candidates.first().bpm
        val targetEnergy = _ui.value.energyTarget
        return candidates.minByOrNull { row ->
            val bpmScore = if (row.bpm > 0f && targetBpm > 0f) {
                val diff = abs(row.bpm - targetBpm)
                val wrap = abs(row.bpm * 2 - targetBpm) // half/double time
                minOf(diff, wrap)
            } else 20f
            val keyScore = harmonicDistance(active.camelotKey, row.camelotKey)
            val energyScore = abs(energyFromBpm(row.bpm) - targetEnergy) * 40f
            bpmScore + keyScore * 10f + energyScore
        }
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

    private fun chooseFlavor(p: DjPersonality, intensity: Float): TransitionFlavor {
        return when (p) {
            DjPersonality.AFROBEATS -> if (intensity > 0.7f) TransitionFlavor.DROP_SWAP else TransitionFlavor.BASS_SWAP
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

    private fun activeStandby(st: DjConsoleState): Pair<DeckUiState, DeckUiState> {
        val a = st.deckA; val b = st.deckB
        // prefer the one that's playing and closer to end as active; standby is the other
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

    private fun remainingMs(d: DeckUiState): Long = (d.durationMs - d.positionMs).coerceAtLeast(0L)

    private fun lerp(a: Float, b: Float, p: Float): Float = a + (b - a) * p
    private fun ease(p: Float): Float = (p * p * (3f - 2f * p)).coerceIn(0f, 1f) // smoothstep
}
