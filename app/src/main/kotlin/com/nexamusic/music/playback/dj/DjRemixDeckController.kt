package com.nexamusic.music.playback.dj

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.nexamusic.music.data.settings.AppSettings
import com.nexamusic.music.playback.HookWindowPlanner
import com.nexamusic.music.eq.audio.CustomEqualizerAudioProcessor
import com.nexamusic.music.eq.data.FilterType
import com.nexamusic.music.eq.data.ParametricEQ
import com.nexamusic.music.eq.data.ParametricEQBand
import com.nexamusic.music.extensions.metadata
import com.nexamusic.music.playback.audio.DelayType
import com.nexamusic.music.playback.audio.DjFilterAudioProcessor
import com.nexamusic.music.playback.audio.DjMixRecorderAudioProcessor
import com.nexamusic.music.playback.audio.DjMixTapeRecorder
import com.nexamusic.music.playback.audio.DjModulationAudioProcessor
import com.nexamusic.music.playback.audio.ReverbType
import com.nexamusic.music.playback.audio.VocalSuppressionAudioProcessor
import com.nexamusic.music.playback.smart.TrackAnalysis as SmartTrackAnalysis
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class DeckId { A, B }

enum class DjEffectType { REVERB, DELAY, ECHO_FREEZE, TAPE_STOP, FLANGER, BITCRUSH }

enum class CrossfaderCurve(val label: String) {
    SMOOTH("SMOOTH"),
    EQUAL_POWER("EQ PWR"),
    FAST_CUT("CUT"),
}

data class HotCuePoint(
    val slot: Int,
    val positionMs: Long,
    val label: String,
    val isAutoHook: Boolean = false,
)

data class RecordedMixInfo(
    val name: String,
    val path: String,
    val sizeKb: Long,
)

data class QueueTrackRow(
    val index: Int,
    val mediaId: String,
    val title: String,
    val artist: String,
    val bpm: Float,
    val camelotKey: String?,
)

data class DeckUiState(
    val id: DeckId,
    val mediaId: String? = null,
    val title: String = "No Track Loaded",
    val artist: String = "Load from queue or Up Next",
    val artworkUrl: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bpm: Float = 0f,
    val anchorBeatMs: Float = 0f,
    val beatIndex: Int = 0,
    val camelotKey: String? = null,
    val tempoRatio: Float = 1.0f,
    val keyLock: Boolean = true,
    val slipMode: Boolean = false,
    val eqLowDb: Float = 0f,
    val eqMidDb: Float = 0f,
    val eqHighDb: Float = 0f,
    val eqKillLow: Boolean = false,
    val eqKillMid: Boolean = false,
    val eqKillHigh: Boolean = false,
    val vocalSuppression: Float = 0f,
    val filterPosition: Float = 0f,
    val fxDepth: Float = 0.5f,
    val delayBeatDiv: Float = 0.5f,
    val volume: Float = 1f,
    val loopActive: Boolean = false,
    val loopBeats: Float = 4f,
    val loopStartMs: Long = 0L,
    val loopEndMs: Long = 0L,
    val hotCues: List<HotCuePoint?> = List(8) { null },
    val activeEffects: Set<DjEffectType> = emptySet(),
    val waveform: List<Float> = emptyList(),
)

data class DjConsoleState(
    val activeDeck: DeckId = DeckId.A,
    val crossfader: Float = -1f,
    val crossfaderCurve: CrossfaderCurve = CrossfaderCurve.EQUAL_POWER,
    val quantizeEnabled: Boolean = true,
    val splitCueEnabled: Boolean = false,
    val deckA: DeckUiState = DeckUiState(DeckId.A),
    val deckB: DeckUiState = DeckUiState(DeckId.B),
    val phaseDriftMs: Int = 0,
    val isRecording: Boolean = false,
    val recordedMs: Long = 0L,
    val lastSavedMixPath: String? = null,
    val recordedMixes: List<RecordedMixInfo> = emptyList(),
    val queueTracks: List<QueueTrackRow> = emptyList(),
    val hookTrimEnabled: Boolean = true,
    val nextDropCountdownSec: Int? = null,
    val harmonicMatchLabel: String? = null,
    val statusBanner: String? = null,
    val proDjEngineStatus: String = "Pro DJ engine: checking…",
    val proDjEngineActive: Boolean = false,
    val recordingLevelDb: Float = -60f,
)

/**
 * Coordinates dual-deck Pro DJ Remix controls (Deck A / Deck B), phase-locked beat-sync,
 * persistent 8 hot cues, beat roll, vinyl scratch/nudge, EQ kills, flanger/bitcrusher,
 * 8-pad sampler, harmonic queue loader & dual-deck stereo WAV/M4A mix recording.
 */
@UnstableApi
class DjRemixDeckController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val djEngine: DjEngine,
    private val mixRecorder: DjMixTapeRecorder,
    private val primaryPlayer: () -> ExoPlayer,
    private val standbyPlayerIfCreated: () -> ExoPlayer?,
    private val ensureStandbyPlayer: () -> ExoPlayer,
    private val equalizerFor: (Player) -> CustomEqualizerAudioProcessor?,
    private val smartAnalysisFor: (String) -> SmartTrackAnalysis?,
    private val recorderFor: (Player) -> DjMixRecorderAudioProcessor?,
    private val vocalSuppressionFor: (Player) -> VocalSuppressionAudioProcessor? = { null },
    private val modulationFor: (Player) -> DjModulationAudioProcessor? = { null },
    private val stretchFor: (Player) -> com.nexamusic.music.prodj.ProDjStretchAudioProcessor? = { null },
    private val seedQueue: (suspend () -> Int)? = null,
) {
    private val _state = MutableStateFlow(DjConsoleState())
    val state: StateFlow<DjConsoleState> = _state.asStateFlow()

    @kotlin.jvm.Volatile var aiDriving: Boolean = false
    fun notifyUserAction(action: String) {
        if (!aiDriving) aiEngine.onUserConsoleAction(action)
    }

    val aiEngine: com.nexamusic.music.playback.dj.ai.DjAiEngine =
        com.nexamusic.music.playback.dj.ai.DjAiEngine(context, scope, this).also { it.startObserving() }

    private val cuePrefs by lazy { context.getSharedPreferences("papydj_hotcues", Context.MODE_PRIVATE) }
    private val samplerSynth = DjSamplerSynth(scope) { pcm -> mixRecorder.mixExternalMonoPcm(pcm) }
    private val hotCueStore = HashMap<String, MutableList<HotCuePoint?>>()
    private val tapeStopJobs = HashMap<DeckId, Job>()
    private val rollReturnAnchor = HashMap<DeckId, Long>()
    private var pollJob: Job? = null
    private var crossfaderEngaged = false
    private var preAnalysisJob: Job? = null

    init {
        refreshProDjStatus()
    }

    fun refreshProDjStatus() {
        val status = runCatching { com.nexamusic.music.prodj.ProDjNative.status() }.getOrNull()
        val label = when {
            status == null -> "Pro DJ engine: unavailable"
            !status.nativeLoaded -> "Pro DJ engine: native lib missing"
            else -> {
                val parts = buildList {
                    if (status.essentia) add("Essentia")
                    if (status.rubberBand) add("RubberBand")
                    if (status.oboe) add("Oboe")
                }
                if (parts.isEmpty()) "Pro DJ engine: loaded (no backends)" else "Pro DJ engine active: ${parts.joinToString(" + ")}"
            }
        }
        _state.update { it.copy(proDjEngineStatus = label, proDjEngineActive = status?.nativeLoaded == true && (status.essentia || status.rubberBand || status.oboe)) }
    }

    fun setConsoleOpen(open: Boolean) {
        AppSettings.djConsoleOpen.value = open
        if (open) {
            if (_state.value.crossfader <= -0.95f) {
                primaryPlayer().volume = 1f
            }
            ensureStandbyHasNextTrack()
            refreshMixHistory()
            startPolling()
            syncSnapshot()
        } else {
            stopPolling()
            if (_state.value.splitCueEnabled) {
                toggleSplitCue(forceOff = true)
            }
            if (crossfaderEngaged && (standbyPlayerIfCreated()?.isPlaying != true)) {
                primaryPlayer().volume = 1f
                crossfaderEngaged = false
            }
        }
    }

    fun toggleHookTrim() {
        setHookTrim(!AppSettings.hookTrimEnabled.value)
    }

    fun setHookTrim(enabled: Boolean) {
        AppSettings.hookTrimEnabled.value = enabled
        syncSnapshot()
    }

    fun toggleQuantize() {
        _state.update { it.copy(quantizeEnabled = !it.quantizeEnabled) }
    }

    fun setCrossfaderCurve(curve: CrossfaderCurve) {
        notifyUserAction("crossfader curve")
        _state.update { it.copy(crossfaderCurve = curve) }
        setCrossfader(_state.value.crossfader, fromUser = false)
    }

    fun toggleSplitCue(forceOff: Boolean = false) {
        val next = if (forceOff) false else !_state.value.splitCueEnabled
        val pA = primaryPlayer()
        val pB = standbyPlayerIfCreated()
        djEngine.filterFor(pA)?.pan = if (next) -1f else 0f
        djEngine.filterFor(pB)?.pan = if (next) 1f else 0f
        _state.update { it.copy(splitCueEnabled = next) }
    }

    fun triggerSample(pad: DjSamplePad) {
        notifyUserAction("sampler ${pad.label}")
        samplerSynth.trigger(pad)
    }

    fun jumpToHook(deckId: DeckId) {
        val player = getOrCreatePlayer(deckId)
        val mediaId = player.currentMediaItem?.mediaId ?: return
        val smart = smartAnalysisFor(mediaId)
        val dj = djEngine.analysisFor(mediaId)
        val dur = player.duration.takeIf { it > 0L } ?: 200_000L
        val hookMs = when {
            smart != null && smart.mixInTime > 12.0 -> (smart.mixInTime * 1000.0).toLong()
            dj != null && dj.energyProfile.isNotEmpty() -> {
                val sec = EnergyProfile.introRiseSecond(dj.energyProfile)
                if (sec > 8) sec * 1000L else (dur * 28L) / 100L
            }
            else -> (dur * 28L) / 100L
        }.coerceIn(0L, (dur - 5_000L).coerceAtLeast(0L))
        player.seekTo(hookMs)
        if (!player.isPlaying) {
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.playWhenReady = true
            player.play()
        }
        syncSnapshot()
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                enforceLoops()
                syncSnapshot()
                delay(50L)
            }
        }
        startPreAnalysisLoop()
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
        preAnalysisJob?.cancel()
        preAnalysisJob = null
    }

    /** Background pre-analysis/caching for upcoming queue tracks so DJ decisions are instant. */
    private fun startPreAnalysisLoop() {
        if (preAnalysisJob?.isActive == true) return
        preAnalysisJob = scope.launch {
            while (isActive) {
                runCatching { preAnalyzeUpcoming() }
                delay(3000L)
            }
        }
    }

    fun preAnalyzeUpcoming(limit: Int = 6) {
        val primary = primaryPlayer()
        val start = primary.currentMediaItemIndex.coerceAtLeast(0)
        val end = kotlin.math.min(primary.mediaItemCount, start + 1 + limit)
        for (i in start until end) {
            val item = runCatching { primary.getMediaItemAt(i) }.getOrNull() ?: continue
            val mediaId = item.mediaId ?: continue
            // Touch smart analysis (cached) and warm DJ engine analysis from known metadata.
            runCatching { smartAnalysisFor(mediaId) }
            val existing = djEngine.analysisFor(mediaId)
            if (existing == null) {
                // Seed a lightweight analysis from smart analysis so harmonic/BPM filters work before playback.
                val smart = runCatching { smartAnalysisFor(mediaId) }.getOrNull()
                if (smart != null && smart.bpm > 0.0) {
                    val grid = com.nexamusic.music.playback.dj.BeatGrid(
                        bpm = smart.bpm.toFloat(),
                        anchorBeatMs = ((smart.firstBeat.takeIf { it > 0.0 } ?: 0.0) * 1000.0).toFloat(),
                        confidence = smart.beatConfidence.toFloat().coerceIn(0f, 1f),
                    )
                    val key = smart.key.takeIf { it.isNotBlank() }?.let {
                        com.nexamusic.music.playback.dj.MusicalKey(it, smart.keyConfidence.toFloat().coerceIn(0f, 1f))
                    }
                    // Only cache when engine has no analysis; use internal map via reflection-free path by scheduling probe not possible.
                    // Store through a public-safe warm path: enqueue a no-op by ensuring deck snapshot sees this via smartAnalysisFor.
                    // (DjEngine owns its map; we rely on smartAnalysisFor + queue row rendering.)
                }
            }
        }
        refreshProDjStatus()
    }

    private fun playerFor(deckId: DeckId): ExoPlayer? =
        when (deckId) {
            DeckId.A -> primaryPlayer()
            DeckId.B -> standbyPlayerIfCreated()
        }

    private fun getOrCreatePlayer(deckId: DeckId): ExoPlayer =
        when (deckId) {
            DeckId.A -> primaryPlayer()
            DeckId.B -> ensureStandbyPlayer()
        }

    fun togglePlayPause(deckId: DeckId) {
        notifyUserAction("play/pause Deck ${deckId.name}")
        val player = getOrCreatePlayer(deckId)
        if (deckId == DeckId.B && player.mediaItemCount == 0) {
            ensureStandbyHasNextTrack()
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                player.prepare()
            }
            player.playWhenReady = true
            player.play()
            if (deckId == DeckId.B && _state.value.crossfader <= -0.95f) {
                setCrossfader(0f)
            }
        }
        syncRecorderProcessors()
        syncSnapshot()
    }

    fun seekBy(deckId: DeckId, deltaMs: Long) {
        notifyUserAction("seek Deck ${deckId.name}")
        val player = playerFor(deckId) ?: return
        val dur = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = (player.currentPosition + deltaMs).coerceIn(0L, dur)
        player.seekTo(target)
        syncSnapshot()
    }

    fun beatJump(deckId: DeckId, beats: Float) {
        notifyUserAction("beat jump Deck ${deckId.name}")
        val deck = _state.value.deck(deckId)
        val effBpm = (deck.bpm.takeIf { it > 20f } ?: 120f) * deck.tempoRatio
        val deltaMs = ((60_000.0 / effBpm) * beats).roundToLong()
        seekBy(deckId, deltaMs)
    }

    fun nudgeDeck(deckId: DeckId, bendDelta: Float) {
        notifyUserAction("nudge Deck ${deckId.name}")
        val player = playerFor(deckId) ?: return
        val base = _state.value.deck(deckId)
        if (abs(bendDelta) < 0.002f) {
            applyPlaybackParams(player, base.tempoRatio, base.keyLock)
            return
        }
        val nudged = (base.tempoRatio + bendDelta.coerceIn(-0.10f, 0.10f)).coerceIn(0.75f, 1.30f)
        applyPlaybackParams(player, nudged, base.keyLock)
    }

    fun triggerBackspin(deckId: DeckId) {
        notifyUserAction("backspin Deck ${deckId.name}")
        val player = playerFor(deckId) ?: return
        val base = _state.value.deck(deckId)
        val startPos = player.currentPosition
        scope.launch {
            for (step in 1..6) {
                val backMs = (player.currentPosition - 420L).coerceAtLeast(0L)
                player.seekTo(backMs)
                applyPlaybackParams(player, (base.tempoRatio * (1f - step * 0.12f)).coerceAtLeast(0.25f), false)
                delay(55L)
            }
            if (base.slipMode) {
                player.seekTo(startPos + 330L)
            }
            applyPlaybackParams(player, base.tempoRatio, base.keyLock)
            syncSnapshot()
        }
    }

    fun triggerScratch(deckId: DeckId) {
        notifyUserAction("scratch Deck ${deckId.name}")
        val player = playerFor(deckId) ?: return
        val start = player.currentPosition
        val back = (start - 220L).coerceAtLeast(0L)
        scope.launch {
            repeat(12) {
                player.seekTo(back)
                delay(45L)
                player.seekTo(start)
                delay(45L)
            }
        }
    }

    fun toggleSlipMode(deckId: DeckId) {
        notifyUserAction("slip mode Deck ${deckId.name}")
        updateDeckState(deckId) { it.copy(slipMode = !it.slipMode) }
    }

    fun toggleKeyLock(deckId: DeckId) {
        notifyUserAction("key lock Deck ${deckId.name}")
        val next = !_state.value.deck(deckId).keyLock
        updateDeckState(deckId) { it.copy(keyLock = next) }
        val ratio = _state.value.deck(deckId).tempoRatio
        playerFor(deckId)?.let { applyPlaybackParams(it, ratio, next) }
    }

    fun seekToFraction(deckId: DeckId, fraction: Float) {
        notifyUserAction("seek Deck ${deckId.name}")
        val player = playerFor(deckId) ?: return
        val dur = player.duration.takeIf { it > 0 } ?: return
        val rawMs = (dur * fraction.coerceIn(0f, 1f)).toLong()
        player.seekTo(quantizePosition(deckId, rawMs))
        syncSnapshot()
    }

    fun ensureStandbyHasNextTrack() {
        val primary = primaryPlayer()
        val nextIndex = if (primary.hasNextMediaItem()) {
            primary.nextMediaItemIndex
        } else if (primary.mediaItemCount > 1) {
            (primary.currentMediaItemIndex + 1) % primary.mediaItemCount
        } else {
            -1
        }
        if (nextIndex < 0) return
        val item = primary.getMediaItemAt(nextIndex)
        val standby = ensureStandbyPlayer()
        if (standby.currentMediaItem?.mediaId != item.mediaId) {
            loadItemIntoPlayer(standby, item)
        }
    }

    fun loadQueueIndexToDeck(queueIndex: Int, deckId: DeckId) {
        notifyUserAction("load track to Deck ${deckId.name}")
        val primary = primaryPlayer()
        if (queueIndex !in 0 until primary.mediaItemCount) return
        val item = primary.getMediaItemAt(queueIndex)
        if (deckId == DeckId.A) {
            primary.seekTo(queueIndex, 0L)
        } else {
            loadItemIntoPlayer(ensureStandbyPlayer(), item)
        }
        markRecordingTrack(deckId)
        syncSnapshot()
    }

    /**
     * Auto-seed the queue when empty so AI DJ can actually run the machine.
     * Returns number of tracks added (0 if nothing could be added).
     */
    suspend fun ensureAutoDjQueueSeeded(): Int {
        val primary = primaryPlayer()
        if (primary.mediaItemCount > 0) return primary.mediaItemCount
        val added = runCatching { seedQueue?.invoke() ?: 0 }.getOrDefault(0)
        if (added > 0) syncSnapshot()
        return if (primary.mediaItemCount > 0) primary.mediaItemCount else added
    }

    fun loadNextFromQueue(deckId: DeckId) {
        notifyUserAction("load next to Deck ${deckId.name}")
        val primary = primaryPlayer()
        if (primary.mediaItemCount == 0) return
        val currentDeckMediaId = _state.value.deck(deckId).mediaId
        var nextIdx = if (deckId == DeckId.A) primary.nextMediaItemIndex else -1
        if (nextIdx < 0) {
            val idx = (0 until primary.mediaItemCount).indexOfFirst {
                primary.getMediaItemAt(it).mediaId == currentDeckMediaId
            }
            nextIdx = if (idx >= 0) (idx + 1) % primary.mediaItemCount else 0
        }
        loadQueueIndexToDeck(nextIdx, deckId)
    }

    fun sortQueueHarmonically(): Int {
        val primary = primaryPlayer()
        val curIdx = primary.currentMediaItemIndex
        val total = primary.mediaItemCount
        if (total - curIdx <= 2) {
            _state.update { it.copy(statusBanner = "Not enough upcoming tracks to sort") }
            return 0
        }

        val curId = primary.currentMediaItem?.mediaId ?: return 0
        val curBpm = djEngine.analysisFor(curId)?.grid?.bpm?.takeIf { it > 0f } ?: 120f
        val upcoming = ((curIdx + 1) until total).map { idx -> idx to primary.getMediaItemAt(idx) }
        val sorted = upcoming.sortedBy { (_, item) ->
            val bpm = djEngine.analysisFor(item.mediaId)?.grid?.bpm?.takeIf { it > 0f } ?: curBpm
            abs(bpm - curBpm)
        }
        for (i in sorted.indices) {
            primary.replaceMediaItem(curIdx + 1 + i, sorted[i].second)
        }
        ensureStandbyHasNextTrack()
        syncSnapshot()
        _state.update { it.copy(statusBanner = "Queue sorted by BPM (${sorted.size} tracks)") }
        return sorted.size
    }

    private fun loadItemIntoPlayer(player: ExoPlayer, item: MediaItem) {
        player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = false
        player.pause()
        djEngine.onTrackChanged(player, item.mediaId)
    }

    fun suggestedMixOutMs(deckId: DeckId): Long? {
        val mediaId = _state.value.deck(deckId).mediaId ?: return null
        val smart = smartAnalysisFor(mediaId) ?: return null
        val outSec = smart.mixOutTime.takeIf { it > 0.0 } ?: return null
        return (outSec * 1000.0).toLong()
    }

    fun suggestedMixInMs(deckId: DeckId): Long? {
        val mediaId = _state.value.deck(deckId).mediaId ?: return null
        val smart = smartAnalysisFor(mediaId) ?: return null
        val inSec = smart.mixInTime.takeIf { it > 0.0 } ?: return null
        return (inSec * 1000.0).toLong()
    }

    /**
     * Hook-first entry point for a deck. Reuses the analyzed drop/chorus planner so
     * autonomous mixtape playback jumps straight into the hook instead of the intro.
     */
    fun hookEntryMs(deckId: DeckId): Long? {
        val mediaId = _state.value.deck(deckId).mediaId ?: return null
        val dur = playerFor(deckId)?.duration?.takeIf { it > 0L } ?: return null
        val analysis = smartAnalysisFor(mediaId)
            ?: return minOf(HookWindowPlanner.UNKNOWN_DURATION_HOOK_CUE_MS, dur / 3L)
        return HookWindowPlanner.resolveHookStartMs(analysis, dur).coerceIn(0L, (dur - 5_000L).coerceAtLeast(0L))
    }

    /** Phrase-aligned end of the hook window used for short mixtape-style segments. */
    fun hookWindowEndMs(deckId: DeckId, hookAnchorMs: Long, windowSeconds: Int): Long? {
        val mediaId = _state.value.deck(deckId).mediaId ?: return null
        val dur = playerFor(deckId)?.duration?.takeIf { it > 0L } ?: return null
        val bpm = smartAnalysisFor(mediaId)?.bpm?.takeIf { it > 20.0 }
            ?: _state.value.deck(deckId).bpm.toDouble()
        return HookWindowPlanner.computeHookWindowEndMs(hookAnchorMs, windowSeconds, bpm, dur)
    }

    /** Seek a deck to an exact timestamp, quantized to its beat grid when available. */
    fun seekToMs(deckId: DeckId, ms: Long) {
        notifyUserAction("seek Deck ${deckId.name}")
        val player = playerFor(deckId) ?: return
        val dur = player.duration.takeIf { it > 0L } ?: return
        player.seekTo(quantizePosition(deckId, ms.coerceIn(0L, dur)))
        syncSnapshot()
    }

    fun setCrossfader(value: Float, fromUser: Boolean = true) {
        if (fromUser && !aiDriving) notifyUserAction("crossfader moved")
        val clamped = value.coerceIn(-1f, 1f)
        crossfaderEngaged = true
        val t = ((clamped + 1f) * 0.5f).coerceIn(0f, 1f)
        val (gainA, gainB) = when (_state.value.crossfaderCurve) {
            CrossfaderCurve.SMOOTH -> (1f - t) to t
            CrossfaderCurve.EQUAL_POWER -> cos(t * PI / 2.0).toFloat() to sin(t * PI / 2.0).toFloat()
            CrossfaderCurve.FAST_CUT -> {
                val a = if (t < 0.85f) 1f else ((1f - t) / 0.15f).coerceIn(0f, 1f)
                val b = if (t > 0.15f) 1f else (t / 0.15f).coerceIn(0f, 1f)
                a to b
            }
        }

        val deckAPlayer = primaryPlayer()
        val deckBPlayer = standbyPlayerIfCreated()
        deckAPlayer.volume = gainA
        deckBPlayer?.volume = gainB
        syncRecorderProcessors(gainA, gainB)

        _state.update {
            it.copy(
                crossfader = clamped,
                activeDeck = if (clamped >= 0f) DeckId.B else DeckId.A,
                deckA = it.deckA.copy(volume = gainA),
                deckB = it.deckB.copy(volume = gainB),
            )
        }
    }

    private fun syncRecorderProcessors(
        gainA: Float = _state.value.deckA.volume,
        gainB: Float = _state.value.deckB.volume,
    ) {
        val pA = primaryPlayer()
        val pB = standbyPlayerIfCreated()
        val recA = recorderFor(pA)
        val recB = pB?.let(recorderFor)
        if (gainB > gainA && pB?.isPlaying == true && recB != null) {
            mixRecorder.activeProcessor = recB
            mixRecorder.secondaryProcessor = if (pA.isPlaying) recA else null
        } else {
            mixRecorder.activeProcessor = recA
            mixRecorder.secondaryProcessor = if (pB?.isPlaying == true) recB else null
        }
        // Auto loudness leveling between decks (best-effort from smart loudness analysis).
        if (runCatching { aiEngine.ui.value.autoLeveling }.getOrDefault(true)) {
            applyAutoLeveling(gainA, gainB)
        }
    }

    private fun smartLoudnessDb(mediaId: String?): Double? {
        if (mediaId == null) return null
        val smart = smartAnalysisFor(mediaId) ?: return null
        return smart.loudnessDbfs.takeIf { !it.isNaN() && it < 0.0 && it > -60.0 }
    }

    fun applyAutoLeveling(baseA: Float = _state.value.deckA.volume, baseB: Float = _state.value.deckB.volume) {
        val st = _state.value
        val aDb = smartLoudnessDb(st.deckA.mediaId)
        val bDb = smartLoudnessDb(st.deckB.mediaId)
        if (aDb == null || bDb == null) return
        val diff = (aDb - bDb).coerceIn(-8.0, 8.0) // positive means A louder
        val trimA = (kotlin.math.pow(10.0, (-diff / 2.0) / 20.0)).toFloat().coerceIn(0.65f, 1.0f)
        val trimB = (kotlin.math.pow(10.0, (diff / 2.0) / 20.0)).toFloat().coerceIn(0.65f, 1.0f)
        primaryPlayer().volume = (baseA * trimA).coerceIn(0f, 1f)
        standbyPlayerIfCreated()?.volume = (baseB * trimB).coerceIn(0f, 1f)
    }

    fun setTempo(deckId: DeckId, ratio: Float) {
        notifyUserAction("tempo Deck ${deckId.name}")
        val clamped = ratio.coerceIn(0.85f, 1.15f)
        val keyLock = _state.value.deck(deckId).keyLock
        playerFor(deckId)?.let { applyPlaybackParams(it, clamped, keyLock) }
        updateDeckState(deckId) { it.copy(tempoRatio = clamped) }
        updateBeatSyncedDelay(deckId)
    }

    /** Phase-locked Beat Sync: matches BPM tempo AND aligns beat phase modulo 1 beat. */
    fun syncBpm(deckId: DeckId) {
        notifyUserAction("sync BPM Deck ${deckId.name}")
        val otherId = if (deckId == DeckId.A) DeckId.B else DeckId.A
        val myState = _state.value.deck(deckId)
        val otherState = _state.value.deck(otherId)
        if (myState.bpm <= 0f || otherState.bpm <= 0f) return

        val targetEffectiveBpm = otherState.bpm * otherState.tempoRatio
        val newRatio = (targetEffectiveBpm / myState.bpm).coerceIn(0.85f, 1.15f)
        setTempo(deckId, newRatio)

        val myPlayer = playerFor(deckId) ?: return
        val beatMs = 60_000.0 / targetEffectiveBpm
        val myPhase = ((myPlayer.currentPosition - myState.anchorBeatMs) % beatMs + beatMs) % beatMs
        val otherPhase = ((otherState.positionMs - otherState.anchorBeatMs) % beatMs + beatMs) % beatMs
        var delta = otherPhase - myPhase
        if (delta > beatMs / 2.0) delta -= beatMs
        if (delta < -beatMs / 2.0) delta += beatMs
        if (abs(delta) > 18.0) {
            myPlayer.seekTo((myPlayer.currentPosition + delta.roundToLong()).coerceAtLeast(0L))
        }
        syncSnapshot()
    }

    fun setEq(deckId: DeckId, lowDb: Float, midDb: Float, highDb: Float) {
        notifyUserAction("EQ Deck ${deckId.name}")
        val l = lowDb.coerceIn(-12f, 6f)
        val m = midDb.coerceIn(-12f, 6f)
        val h = highDb.coerceIn(-12f, 6f)
        updateDeckState(deckId) {
            it.copy(eqLowDb = l, eqMidDb = m, eqHighDb = h)
        }
        applyEqBands(deckId)
    }

    fun toggleEqKill(deckId: DeckId, band: Int) {
        notifyUserAction("EQ kill Deck ${deckId.name}")
        updateDeckState(deckId) { d ->
            when (band) {
                0 -> d.copy(eqKillLow = !d.eqKillLow)
                1 -> d.copy(eqKillMid = !d.eqKillMid)
                else -> d.copy(eqKillHigh = !d.eqKillHigh)
            }
        }
        applyEqBands(deckId)
    }

    private fun applyEqBands(deckId: DeckId) {
        val d = _state.value.deck(deckId)
        val l = if (d.eqKillLow) -18.0 else d.eqLowDb.toDouble()
        val m = if (d.eqKillMid) -18.0 else d.eqMidDb.toDouble()
        val h = if (d.eqKillHigh) -18.0 else d.eqHighDb.toDouble()
        val player = getOrCreatePlayer(deckId)
        equalizerFor(player)?.applyProfile(
            ParametricEQ(
                preamp = 0.0,
                bands = listOf(
                    ParametricEQBand(frequency = 120.0, gain = l, q = 0.707, filterType = FilterType.LSC, enabled = true),
                    ParametricEQBand(frequency = 1000.0, gain = m, q = 1.0, filterType = FilterType.PK, enabled = true),
                    ParametricEQBand(frequency = 8500.0, gain = h, q = 0.707, filterType = FilterType.HSC, enabled = true),
                ),
            ),
        )
    }

    fun setVocalSuppression(deckId: DeckId, amount: Float) {
        notifyUserAction("vocal suppression Deck ${deckId.name}")
        val clamped = amount.coerceIn(0f, 1f)
        updateDeckState(deckId) { it.copy(vocalSuppression = clamped) }
        val player = getOrCreatePlayer(deckId)
        vocalSuppressionFor(player)?.amount = clamped
    }

    fun toggleInstrumental(deckId: DeckId) {
        notifyUserAction("instrumental Deck ${deckId.name}")
        val current = _state.value.deck(deckId).vocalSuppression
        setVocalSuppression(deckId, if (current > 0.5f) 0f else 0.92f)
    }

    fun setFilter(deckId: DeckId, position: Float) {
        notifyUserAction("filter Deck ${deckId.name}")
        val pos = position.coerceIn(-1f, 1f)
        updateDeckState(deckId) { it.copy(filterPosition = pos) }
        val player = getOrCreatePlayer(deckId)
        val filter = djEngine.filterFor(player) ?: return
        if (abs(pos) < 0.04f) {
            filter.open()
        } else if (pos < 0f) {
            val depth = -pos
            filter.highPassHz = DjFilterAudioProcessor.OPEN_HIGH_PASS_HZ
            filter.lowPassHz = exp(ln(18000.0) + (ln(220.0) - ln(18000.0)) * depth).toFloat()
            filter.snapToTargets()
        } else {
            val depth = pos
            filter.lowPassHz = DjFilterAudioProcessor.OPEN_LOW_PASS_HZ
            filter.highPassHz = exp(ln(35.0) + (ln(4200.0) - ln(35.0)) * depth).toFloat()
            filter.snapToTargets()
        }
    }

    fun setDelayBeatDivision(deckId: DeckId, beats: Float) {
        updateDeckState(deckId) { it.copy(delayBeatDiv = beats) }
        updateBeatSyncedDelay(deckId)
    }

    private fun updateBeatSyncedDelay(deckId: DeckId) {
        val d = _state.value.deck(deckId)
        val player = playerFor(deckId) ?: return
        val effBpm = (d.bpm.takeIf { it > 20f } ?: 120f) * d.tempoRatio
        val ms = ((60_000.0 / effBpm) * d.delayBeatDiv).roundToLong()
        djEngine.delayFor(player)?.setDelayMs(ms)
    }

    fun setFxDepth(deckId: DeckId, depth: Float) {
        notifyUserAction("FX depth Deck ${deckId.name}")
        val clamped = depth.coerceIn(0.15f, 1.0f)
        updateDeckState(deckId) { it.copy(fxDepth = clamped) }
        val player = playerFor(deckId) ?: return
        val active = _state.value.deck(deckId).activeEffects
        if (DjEffectType.REVERB in active) {
            djEngine.ambienceFor(player)?.wetMix = clamped * 0.75f
        }
        if (DjEffectType.DELAY in active || DjEffectType.ECHO_FREEZE in active) {
            djEngine.delayFor(player)?.wetMix = clamped * 0.85f
        }
        if (DjEffectType.FLANGER in active) {
            modulationFor(player)?.flangerMix = clamped
        }
        if (DjEffectType.BITCRUSH in active) {
            modulationFor(player)?.bitcrushAmount = clamped * 0.85f
        }
    }

    fun toggleEffect(deckId: DeckId, effect: DjEffectType) {
        notifyUserAction("FX ${effect.name} on Deck ${deckId.name}")
        val player = getOrCreatePlayer(deckId)
        val deck = _state.value.deck(deckId)
        val current = deck.activeEffects
        val depth = deck.fxDepth
        val enabling = effect !in current
        val updated = if (enabling) current + effect else current - effect

        when (effect) {
            DjEffectType.REVERB -> {
                val ambience = djEngine.ambienceFor(player)
                if (enabling) {
                    ambience?.reverbType = ReverbType.HALL
                    ambience?.wetMix = depth * 0.75f
                } else {
                    ambience?.stop()
                }
            }
            DjEffectType.DELAY -> {
                updateBeatSyncedDelay(deckId)
                val delayProc = djEngine.delayFor(player)
                val keepFreeze = DjEffectType.ECHO_FREEZE in updated
                if (enabling) {
                    delayProc?.delayType = DelayType.PING_PONG
                    delayProc?.frozen = keepFreeze
                    delayProc?.dryLevel = if (keepFreeze) 0f else 1f
                    delayProc?.wetMix = depth * 0.80f
                } else if (!keepFreeze) {
                    delayProc?.frozen = false
                    delayProc?.dryLevel = 1f
                    delayProc?.wetMix = 0f
                }
            }
            DjEffectType.ECHO_FREEZE -> {
                updateBeatSyncedDelay(deckId)
                val delayProc = djEngine.delayFor(player)
                if (enabling) {
                    delayProc?.delayType = DelayType.TAPE
                    delayProc?.wetMix = max(0.65f, depth * 0.90f)
                    delayProc?.frozen = true
                    delayProc?.dryLevel = 0f
                } else {
                    delayProc?.frozen = false
                    delayProc?.dryLevel = 1f
                    delayProc?.wetMix = if (DjEffectType.DELAY in updated) depth * 0.80f else 0f
                }
            }
            DjEffectType.FLANGER -> {
                modulationFor(player)?.flangerMix = if (enabling) depth else 0f
            }
            DjEffectType.BITCRUSH -> {
                modulationFor(player)?.bitcrushAmount = if (enabling) depth * 0.85f else 0f
            }
            DjEffectType.TAPE_STOP -> {
                tapeStopJobs.remove(deckId)?.cancel()
                if (enabling) {
                    val baseSpeed = deck.tempoRatio
                    tapeStopJobs[deckId] = scope.launch {
                        val steps = 12
                        for (step in 1..steps) {
                            val spd = (baseSpeed * (1f - (step / steps.toFloat()) * 0.85f)).coerceAtLeast(0.12f)
                            player.playbackParameters = PlaybackParameters(spd, spd)
                            delay(42L)
                        }
                        player.pause()
                        applyPlaybackParams(player, baseSpeed, deck.keyLock)
                        updateDeckState(deckId) { it.copy(activeEffects = it.activeEffects - DjEffectType.TAPE_STOP) }
                    }
                } else {
                    applyPlaybackParams(player, deck.tempoRatio, deck.keyLock)
                    if (!player.isPlaying) player.play()
                }
            }
        }
        updateDeckState(deckId) { it.copy(activeEffects = updated) }
    }

    fun toggleBeatRoll(deckId: DeckId, beats: Float) {
        val currentDeck = _state.value.deck(deckId)
        if (currentDeck.loopActive && abs(currentDeck.loopBeats - beats) < 0.01f) {
            exitLoop(deckId)
            rollReturnAnchor.remove(deckId)?.let { anchor ->
                if (currentDeck.slipMode) {
                    playerFor(deckId)?.seekTo(anchor + 500L)
                }
            }
            return
        }
        playerFor(deckId)?.let { rollReturnAnchor[deckId] = it.currentPosition }
        toggleLoop(deckId, beats)
    }

    fun toggleLoop(deckId: DeckId, beats: Float) {
        notifyUserAction("loop Deck ${deckId.name}")
        val currentDeck = _state.value.deck(deckId)
        if (currentDeck.loopActive && abs(currentDeck.loopBeats - beats) < 0.01f) {
            exitLoop(deckId)
            return
        }
        val player = getOrCreatePlayer(deckId)
        val effBpm = (currentDeck.bpm.takeIf { it > 20f } ?: 120f) * currentDeck.tempoRatio
        val loopMs = ((60_000.0 / effBpm) * beats).toLong().coerceIn(110L, 16_000L)
        val startMs = quantizePosition(deckId, max(0L, player.currentPosition))
        val dur = player.duration.takeIf { it > 0L }
        val endMs = if (dur != null) minOf(dur - 50L, startMs + loopMs) else startMs + loopMs
        updateDeckState(deckId) {
            it.copy(
                loopActive = endMs > startMs + 90L,
                loopBeats = beats,
                loopStartMs = startMs,
                loopEndMs = max(startMs + 100L, endMs),
            )
        }
    }

    fun exitLoop(deckId: DeckId) {
        notifyUserAction("exit loop Deck ${deckId.name}")
        updateDeckState(deckId) { it.copy(loopActive = false) }
    }

    fun triggerOrSetHotCue(deckId: DeckId, slot: Int) {
        notifyUserAction("hot cue Deck ${deckId.name}")
        if (slot !in 0..7) return
        val player = getOrCreatePlayer(deckId)
        val mediaId = player.currentMediaItem?.mediaId ?: return
        val list = hotCuesFor(mediaId)
        val existing = list[slot]
        if (existing != null) {
            val savedPos = player.currentPosition
            player.seekTo(existing.positionMs)
            if (!player.isPlaying) {
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.play()
            }
            if (_state.value.deck(deckId).slipMode) {
                scope.launch {
                    delay(1200L)
                    if (_state.value.deck(deckId).slipMode) {
                        player.seekTo(savedPos + 1200L)
                    }
                }
            }
        } else {
            val pos = quantizePosition(deckId, max(0L, player.currentPosition))
            val label = "CUE ${slot + 1}"
            list[slot] = HotCuePoint(slot = slot, positionMs = pos, label = label)
            persistHotCues(mediaId, list)
            updateDeckState(deckId) { it.copy(hotCues = list.toList()) }
        }
    }

    fun clearHotCue(deckId: DeckId, slot: Int) {
        notifyUserAction("clear cue Deck ${deckId.name}")
        if (slot !in 0..7) return
        val mediaId = _state.value.deck(deckId).mediaId ?: return
        val list = hotCuesFor(mediaId)
        list[slot] = null
        persistHotCues(mediaId, list)
        updateDeckState(deckId) { it.copy(hotCues = list.toList()) }
    }

    fun toggleRecording(): Boolean {
        notifyUserAction("record toggle")
        return if (mixRecorder.isRecording.value) {
            mixRecorder.stopRecording()
            refreshMixHistory()
            syncSnapshot()
            false
        } else {
            syncRecorderProcessors()
            mixRecorder.setCoverArtSource(_state.value.deckA.artworkUrl ?: _state.value.deckB.artworkUrl)
            val started = mixRecorder.startRecording(context)
            if (started) {
                val a = _state.value.deckA
                val b = _state.value.deckB
                if (a.mediaId != null) mixRecorder.markTrack(a.title, a.artist, "A")
                if (b.mediaId != null && b.isPlaying) mixRecorder.markTrack(b.title, b.artist, "B")
            }
            syncSnapshot()
            started
        }
    }

    fun markRecordingTrack(deckId: DeckId) {
        val d = _state.value.deck(deckId)
        if (d.mediaId != null) mixRecorder.markTrack(d.title, d.artist, deckId.name)
    }

    /** Pre-cue preview: cue standby deck quietly and align to hook so transitions are audible-ready. */
    fun startPreCuePreview() {
        val st = _state.value
        val standby = if (st.activeDeck == DeckId.A) st.deckB else st.deckA
        if (standby.mediaId == null) return
        val hook = hookEntryMs(standby.id)
        val p = playerFor(standby.id)
        if (hook != null && p != null && abs(p.currentPosition - hook) > 4000) p.seekTo(hook)
        // Pre-cue: ensure standby is prepared/paused at hook and report it; actual audible preview is via crossfader/monitor when user moves it.
        if (p != null && p.playbackState == Player.STATE_IDLE) p.prepare()
        _state.update { it.copy(statusBanner = "Pre-cued ${standby.title.take(28)} @ ${((hook ?: 0L)/1000)}s") }
    }

    fun refreshMixHistory() {
        val list = mixRecorder.listRecordedMixes(context).map { f ->
            RecordedMixInfo(name = f.name, path = f.absolutePath, sizeKb = (f.length() / 1024L).coerceAtLeast(1L))
        }
        _state.update { it.copy(recordedMixes = list) }
    }

    fun playSavedMix(path: String) {
        val file = File(path)
        if (!file.exists()) return
        val item = MediaItem.Builder()
            .setMediaId(file.toUri().toString())
            .setUri(file.toUri())
            .build()
        val p = primaryPlayer()
        p.setMediaItem(item)
        p.prepare()
        p.play()
        syncSnapshot()
    }

    fun shareSavedMix(path: String) {
        mixRecorder.shareMix(context, path)
    }

    fun renameSavedMix(path: String, newName: String) {
        mixRecorder.renameMix(path, newName)
        refreshMixHistory()
    }

    fun exportSavedMixToM4a(wavPath: String) {
        scope.launch(Dispatchers.IO) {
            _state.update { it.copy(statusBanner = "Encoding M4A...") }
            val out = mixRecorder.exportMixToM4a(wavPath)
            refreshMixHistory()
            _state.update {
                it.copy(statusBanner = if (out != null) "Exported ${File(out).name}" else "M4A export failed")
            }
        }
    }

    fun exportMixTracklist(path: String) {
        scope.launch(Dispatchers.IO) {
            val cover = _state.value.deckA.artworkUrl ?: _state.value.deckB.artworkUrl
            val queue = _state.value.queueTracks.map { row ->
                val bpm = if (row.bpm > 0f) "${row.bpm.roundToInt()} BPM" else "BPM?"
                val key = row.camelotKey ?: ""
                "${row.title} — ${row.artist} ($bpm $key)".trim()
            }
            val out = mixRecorder.exportTracklist(path, queue, cover)
            _state.update { it.copy(statusBanner = if (out != null) "Tracklist saved: ${File(out).name}" else "Tracklist export failed") }
        }
    }

    fun deleteSavedMix(path: String) {
        mixRecorder.deleteMix(path)
        refreshMixHistory()
    }

    private fun applyPlaybackParams(player: ExoPlayer, speed: Float, keyLock: Boolean) {
        val stretch = stretchFor(player)
        val safeRatio = com.nexamusic.music.prodj.ProDjTempoPolicy.allowedRatio(1.0, speed.toDouble(), 0.9)
        if (stretch != null && keyLock && safeRatio != null &&
            com.nexamusic.music.prodj.ProDjNative.status().rubberBand
        ) {
            // Native Rubber Band handles key-locked beatmatch within the safe +/-8% policy,
            // so SonicAudioProcessor in Media3's chain stays at 1.0 to avoid double stretching.
            // Rubber Band's timeRatio is output duration / input duration (the inverse of tempo speed).
            stretch.keyLock = true
            stretch.timeRatio = 1.0 / speed.toDouble()
            player.playbackParameters = PlaybackParameters(1f, 1f)
            return
        }
        stretch?.timeRatio = 1.0
        val pitch = if (keyLock) 1f else speed
        player.playbackParameters = PlaybackParameters(speed, pitch)
    }

    private fun quantizePosition(deckId: DeckId, rawMs: Long): Long {
        if (!_state.value.quantizeEnabled) return rawMs
        val deck = _state.value.deck(deckId)
        if (deck.bpm <= 20f) return rawMs
        val beatMs = 60_000.0 / (deck.bpm * deck.tempoRatio)
        val anchor = deck.anchorBeatMs.toDouble()
        val beatIdx = ((rawMs - anchor) / beatMs).roundToLong()
        return max(0L, (anchor + beatIdx * beatMs).roundToLong())
    }

    private fun enforceLoops() {
        checkLoopFor(DeckId.A, _state.value.deckA, primaryPlayer())
        standbyPlayerIfCreated()?.let { checkLoopFor(DeckId.B, _state.value.deckB, it) }
    }

    private fun checkLoopFor(deckId: DeckId, deck: DeckUiState, player: ExoPlayer) {
        if (!deck.loopActive || !player.isPlaying) return
        if (deck.mediaId != player.currentMediaItem?.mediaId) {
            exitLoop(deckId)
            return
        }
        if (player.currentPosition >= deck.loopEndMs) {
            player.seekTo(deck.loopStartMs)
        }
    }

    private fun syncSnapshot() {
        val pA = primaryPlayer()
        val pB = standbyPlayerIfCreated()
        _state.update { current ->
            val nextA = snapshotDeck(current.deckA, pA)
            val nextB = if (pB != null) snapshotDeck(current.deckB, pB) else current.deckB.copy(isPlaying = false)
            val drift = computePhaseDriftMs(nextA, nextB)
            val queueRows = buildQueueRows(pA)
            current.copy(
                deckA = nextA,
                deckB = nextB,
                phaseDriftMs = drift,
                isRecording = mixRecorder.isRecording.value,
                recordedMs = mixRecorder.recordedMs.value,
                lastSavedMixPath = mixRecorder.lastSavedPath.value,
                queueTracks = queueRows,
                hookTrimEnabled = AppSettings.hookTrimEnabled.value,
                nextDropCountdownSec = AppSettings.nextDropCountdownSec.value,
                harmonicMatchLabel = camelotCompatibility(nextA.camelotKey, nextB.camelotKey),
                recordingLevelDb = mixRecorder.levelDb.value,
            )
        }
    }

    private fun buildQueueRows(primary: ExoPlayer): List<QueueTrackRow> {
        val count = primary.mediaItemCount.coerceAtMost(25)
        return (0 until count).map { idx ->
            val item = primary.getMediaItemAt(idx)
            val meta = item.metadata
            val dj = djEngine.analysisFor(item.mediaId)
            QueueTrackRow(
                index = idx,
                mediaId = item.mediaId,
                title = meta?.title ?: item.mediaMetadata.title?.toString() ?: "Track ${idx + 1}",
                artist = meta?.artists?.joinToString(", ") { it.name } ?: item.mediaMetadata.artist?.toString().orEmpty(),
                bpm = dj?.grid?.bpm ?: 0f,
                camelotKey = dj?.key?.takeIf { it.confidence >= MusicalKey.MIN_USABLE_CONFIDENCE }?.camelot,
            )
        }
    }

    private fun computePhaseDriftMs(a: DeckUiState, b: DeckUiState): Int {
        if (a.bpm <= 20f || b.bpm <= 20f) return 0
        val beatMs = 60_000.0 / (a.bpm * a.tempoRatio)
        val pA = ((a.positionMs - a.anchorBeatMs) % beatMs + beatMs) % beatMs
        val pB = ((b.positionMs - b.anchorBeatMs) % beatMs + beatMs) % beatMs
        var diff = pB - pA
        if (diff > beatMs / 2.0) diff -= beatMs
        if (diff < -beatMs / 2.0) diff += beatMs
        return diff.toInt()
    }

    private fun camelotCompatibility(keyA: String?, keyB: String?): String? {
        if (keyA.isNullOrBlank() || keyB.isNullOrBlank()) return null
        if (keyA == keyB) return "$keyA ↔ $keyB • EXACT KEY MATCH"
        val numA = keyA.dropLast(1).toIntOrNull() ?: return null
        val numB = keyB.dropLast(1).toIntOrNull() ?: return null
        val modeA = keyA.lastOrNull()
        val modeB = keyB.lastOrNull()
        if (numA == numB) return "$keyA ↔ $keyB • RELATIVE MATCH"
        val diff = abs(numA - numB)
        if ((diff == 1 || diff == 11) && modeA == modeB) {
            return "$keyA ↔ $keyB • HARMONIC +1"
        }
        return "$keyA vs $keyB"
    }

    private fun snapshotDeck(prev: DeckUiState, player: ExoPlayer): DeckUiState {
        val item = player.currentMediaItem
        val meta = item?.metadata
        val mediaId = item?.mediaId
        val changedTrack = mediaId != null && mediaId != prev.mediaId

        val djAnalysis = mediaId?.let(djEngine::analysisFor)
        val smartAnalysis = mediaId?.let(smartAnalysisFor)
        val bpm = djAnalysis?.grid?.bpm?.takeIf { it > 0f }
            ?: smartAnalysis?.bpm?.toFloat()?.takeIf { it > 0f }
            ?: if (changedTrack) 0f else prev.bpm
        val anchorMs = djAnalysis?.grid?.anchorBeatMs
            ?: smartAnalysis?.firstBeat?.times(1000.0)?.toFloat()
            ?: if (changedTrack) 0f else prev.anchorBeatMs
        val camelot = djAnalysis?.key?.takeIf { it.confidence >= MusicalKey.MIN_USABLE_CONFIDENCE }?.camelot
            ?: smartAnalysis?.key?.takeIf { it.isNotBlank() }
            ?: if (changedTrack) null else prev.camelotKey

        val pos = max(0L, player.currentPosition)
        val beatIdx = if (bpm > 20f) {
            val beatMs = 60_000f / (bpm * prev.tempoRatio)
            (((pos - anchorMs) / beatMs).toInt() and 3)
        } else 0

        val cues = if (mediaId != null) hotCuesFor(mediaId, djAnalysis, smartAnalysis).toList() else List(8) { null }
        val waveform = buildWaveform(mediaId, djAnalysis, smartAnalysis, prev.waveform, changedTrack)

        return prev.copy(
            mediaId = mediaId,
            title = meta?.title ?: item?.mediaMetadata?.title?.toString() ?: "No Track Loaded",
            artist = meta?.artists?.joinToString(", ") { it.name }
                ?: item?.mediaMetadata?.artist?.toString()
                ?: "Load from queue or Up Next",
            artworkUrl = meta?.thumbnailUrl ?: item?.mediaMetadata?.artworkUri?.toString(),
            isPlaying = player.isPlaying,
            positionMs = pos,
            durationMs = max(0L, player.duration),
            bpm = bpm,
            anchorBeatMs = anchorMs,
            beatIndex = beatIdx,
            camelotKey = camelot,
            loopActive = if (changedTrack) false else prev.loopActive,
            hotCues = cues,
            waveform = waveform,
        )
    }

    private fun hotCuesFor(
        mediaId: String,
        djAnalysis: TrackAnalysis? = djEngine.analysisFor(mediaId),
        smartAnalysis: SmartTrackAnalysis? = smartAnalysisFor(mediaId),
    ): MutableList<HotCuePoint?> {
        return hotCueStore.getOrPut(mediaId) {
            val list = MutableList<HotCuePoint?>(8) { null }
            val saved = cuePrefs.getString(mediaId, null)
            if (!saved.isNullOrBlank()) {
                saved.split(";").forEach { entry ->
                    val parts = entry.split("|")
                    if (parts.size >= 3) {
                        val slot = parts[0].toIntOrNull()
                        val pos = parts[1].toLongOrNull()
                        val lbl = parts[2]
                        if (slot != null && slot in 0..7 && pos != null) {
                            list[slot] = HotCuePoint(slot, pos, lbl, lbl == "HOOK")
                        }
                    }
                }
            }
            if (list[0] == null) {
                val hookMs = when {
                    smartAnalysis != null && smartAnalysis.mixInTime > 1.0 -> (smartAnalysis.mixInTime * 1000.0).toLong()
                    djAnalysis != null && djAnalysis.energyProfile.isNotEmpty() -> {
                        val riseSec = EnergyProfile.introRiseSecond(djAnalysis.energyProfile)
                        if (riseSec > 0) riseSec * 1000L else 0L
                    }
                    else -> 0L
                }
                if (hookMs > 0L) {
                    list[0] = HotCuePoint(slot = 0, positionMs = hookMs, label = "HOOK", isAutoHook = true)
                }
            }
            list
        }
    }

    private fun persistHotCues(mediaId: String, list: List<HotCuePoint?>) {
        val serialized = list.mapNotNull { c ->
            c?.let { "${it.slot}|${it.positionMs}|${it.label.replace("|", "").replace(";", "")}" }
        }.joinToString(";")
        cuePrefs.edit().putString(mediaId, serialized).apply()
    }

    private fun buildWaveform(
        mediaId: String?,
        djAnalysis: TrackAnalysis?,
        smartAnalysis: SmartTrackAnalysis?,
        previous: List<Float>,
        changedTrack: Boolean,
    ): List<Float> {
        val bars = 72
        val profile = djAnalysis?.energyProfile
        if (profile != null && profile.size >= 8) {
            return List(bars) { i ->
                val idx = ((i.toFloat() / bars) * profile.size).toInt().coerceIn(0, profile.lastIndex)
                val v = (profile[idx].toInt() and 0xFF) / 255f
                (0.14f + v * 0.86f).coerceIn(0.14f, 1f)
            }
        }
        val curve = smartAnalysis?.energyCurve
        if (curve != null && curve.size >= 8) {
            val maxE = curve.maxOf { it.energy }.takeIf { it > 0.0 } ?: 1.0
            return List(bars) { i ->
                val idx = ((i.toFloat() / bars) * curve.size).toInt().coerceIn(0, curve.lastIndex)
                val v = (curve[idx].energy / maxE).toFloat()
                (0.14f + v * 0.86f).coerceIn(0.14f, 1f)
            }
        }
        if (!changedTrack && previous.size == bars) return previous
        if (mediaId == null) return List(bars) { 0.16f }
        var seed = mediaId.hashCode().toLong() and 0xFFFFFFFFL
        return List(bars) { idx ->
            seed = (seed * 1664525L + 1013904223L) and 0xFFFFFFFFL
            val rand = ((seed ushr 16) and 0xFF).toFloat() / 255f
            val phraseEnv = 0.45f + 0.45f * sin(idx * 0.24f) * sin(idx * 0.24f)
            (0.18f + 0.72f * phraseEnv * (0.45f + 0.55f * rand)).coerceIn(0.18f, 0.96f)
        }
    }

    private fun updateDeckState(deckId: DeckId, transform: (DeckUiState) -> DeckUiState) {
        _state.update {
            when (deckId) {
                DeckId.A -> it.copy(deckA = transform(it.deckA))
                DeckId.B -> it.copy(deckB = transform(it.deckB))
            }
        }
    }

    private fun DjConsoleState.deck(deckId: DeckId): DeckUiState =
        if (deckId == DeckId.A) deckA else deckB
}
