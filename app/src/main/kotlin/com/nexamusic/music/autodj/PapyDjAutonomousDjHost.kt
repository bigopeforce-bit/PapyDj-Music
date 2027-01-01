package com.nexamusic.music.autodj

import android.content.Context
import androidx.datastore.preferences.core.edit
import com.nexamusic.music.ai.AiDjSetBuilder
import com.nexamusic.music.ai.toMediaItems
import com.nexamusic.music.constants.AutoDjMixingEnabledKey
import com.nexamusic.music.constants.HookFirstTrimEnabledKey
import com.nexamusic.music.constants.RemixConsoleEnabledKey
import com.nexamusic.music.db.MusicDatabase
import com.nexamusic.music.db.entities.Song
import com.nexamusic.music.db.entities.SongAnalysisEntity
import com.nexamusic.music.extensions.toMediaItem
import com.nexamusic.music.playback.PlayerConnection
import com.nexamusic.music.playback.audio.DjSetOrderer
import com.nexamusic.music.playback.dj.BeatGrid
import com.nexamusic.music.playback.dj.MusicalKey
import com.nexamusic.music.playback.queues.ListQueue
import com.nexamusic.music.utils.dataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Real-app adapter for [AutonomousDjHost]. Reuses the existing queue, player and DJ engine.
 */
class PapyDjAutonomousDjHost(
    private val context: Context,
    private val database: MusicDatabase,
    private val playerConnection: PlayerConnection,
    scope: CoroutineScope,
) : AutonomousDjHost {

    private val _playback = MutableStateFlow(AutonomousPlaybackSnapshot())
    override val playback: StateFlow<AutonomousPlaybackSnapshot> = _playback.asStateFlow()

    init {
        scope.launch { playerConnection.isPlaying.collectLatest { updateSnapshot(isPlaying = it) } }
        scope.launch { playerConnection.mediaMetadata.collectLatest { updateSnapshot() } }
        scope.launch { playerConnection.queueWindows.collectLatest { updateSnapshot() } }
    }

    private fun updateSnapshot(isPlaying: Boolean = _playback.value.isPlaying) {
        val meta = playerConnection.mediaMetadata.value
        val player = runCatching { playerConnection.player }.getOrNull()
        val nextTitle = runCatching {
            val nextIndex = (player?.currentMediaItemIndex ?: -1) + 1
            val count = player?.mediaItemCount ?: 0
            if (nextIndex in 0 until count) {
                player?.getMediaItemAt(nextIndex)?.mediaMetadata?.title?.toString()
            } else null
        }.getOrNull()
        val status = when {
            !isPlaying && meta == null -> "Ready"
            isPlaying -> "Mixing live"
            else -> "Paused"
        }
        _playback.value = AutonomousPlaybackSnapshot(
            isPlaying = isPlaying,
            currentTitle = meta?.title?.takeIf { it.isNotBlank() },
            currentArtist = meta?.artists?.firstOrNull()?.name?.takeIf { it.isNotBlank() },
            nextTitle = nextTitle?.takeIf { it.isNotBlank() },
            status = status,
        )
    }

    override suspend fun discoverSelectQueueAndStart(
        config: AutonomousDjConfig,
        onProgress: suspend (String) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        var items = if (config.preferLocalLibrary) {
            onProgress("Local library only — remote music sources disabled.")
            buildLocalOnlyItems(config, onProgress, localOnly = true)
        } else {
            runCatching { buildOnlineItems(config, onProgress) }.getOrElse {
                onProgress("Online DJ selection unavailable (${it.message ?: "error"}). Falling back to local library…")
                emptyList()
            }
        }
        if (items.isEmpty() && !config.preferLocalLibrary) {
            onProgress("No online matches — falling back to local library…")
            items = runCatching { buildLocalOnlyItems(config, onProgress, localOnly = false) }.getOrDefault(emptyList())
        }
        if (items.isEmpty()) {
            onProgress("No playable songs were found. Add songs to your library or connect a music source, then try again.")
            return@withContext 0
        }

        onProgress("Enabling DJ Remix / Auto-mix…")
        context.dataStore.edit { prefs ->
            prefs[RemixConsoleEnabledKey] = true
            prefs[AutoDjMixingEnabledKey] = true
            prefs[HookFirstTrimEnabledKey] = true
        }
        if (config.includeHype) {
            onProgress("Hype preference on — use the DJ console for live drums/FX.")
        }
        onProgress("Starting playback of ${items.size} selected tracks…")
        withContext(Dispatchers.Main) {
            playerConnection.playQueue(
                ListQueue(title = "AI DJ: ${config.genres.joinToString { it.label }}", items = items),
                force = true,
            )
        }
        onProgress("AI DJ is mixing ${items.size} selected tracks.")
        items.size
    }

    /** Uses AiDjSetBuilder's real discovery/selection/ordering and the existing playback queue. */
    private suspend fun buildOnlineItems(
        config: AutonomousDjConfig,
        onProgress: suspend (String) -> Unit,
    ): List<androidx.media3.common.MediaItem> {
        val prompt = config.toPrompt()
        onProgress("Discovering songs for: ${config.genres.joinToString { it.label }}…")
        val result = AiDjSetBuilder.buildSet(
            context = context,
            database = database,
            prompt = prompt,
            seedSongId = null,
            songCount = 0,
            targetDurationSeconds = config.duration.seconds ?: 3600L,
            minEnergy = null,
            concertMode = config.style in setOf(DjMixStyle.CLUB, DjMixStyle.NONSTOP, DjMixStyle.HYPE),
            onLog = { onProgress(it) },
        ) ?: return emptyList()

        // Apply energy as a soft preference; tracks without analysis are kept as fallback.
        val minEnergy = config.energy.minEnergy
        var finalResult = result
        if (minEnergy != null) {
            val analyses = database.songAnalyses(
                result.orderedIds,
                SongAnalysisEntity.CURRENT_ANALYSIS_VERSION,
            ).associateBy { it.id }
            val high = result.orderedIds.filter { id ->
                analyses[id]?.let { energyFromBpm(it.bpm) >= minEnergy } == true
            }
            if (high.size >= 4 && high.size < result.orderedIds.size) {
                onProgress("Kept ${high.size}/${result.orderedIds.size} tracks matching ${config.energy.label.lowercase()} energy.")
                finalResult = result.copy(
                    orderedIds = high,
                    orderedTitles = high.mapNotNull { id ->
                        result.songsById[id]?.title ?: result.seedSong?.takeIf { it.song.id == id }?.song?.title
                    },
                )
            } else {
                onProgress("Using the full selected set (not enough analysed tracks to filter).")
            }
        }
        return finalResult.toMediaItems()
    }

    /** Local selection: orders with the app's BPM/key orderer. Falls back to any available songs when local-only has none. */
    private suspend fun buildLocalOnlyItems(
        config: AutonomousDjConfig,
        onProgress: suspend (String) -> Unit,
        localOnly: Boolean,
    ): List<androidx.media3.common.MediaItem> {
        val keywords = config.genres.filterNot { it == DjGenre.MIXED }
            .flatMap { genre -> genre.label.lowercase().split(" ", "-", "&").filter { it.length >= 3 } }
            .toSet()
        val local = database.allSearchableSongs(localOnly = true).first()
        val all = if (local.isNotEmpty()) local else if (localOnly) emptyList() else database.allSearchableSongs(localOnly = false).first()
        if (all.isEmpty()) {
            onProgress(if (localOnly) "No downloaded/local songs found." else "No songs found in your library.")
            return emptyList()
        }
        val matched = all.filter { song ->
            val haystack = (song.song.title + " " + song.artists.joinToString { it.name } + " " + (song.album?.title ?: "")).lowercase()
            keywords.isEmpty() || keywords.any { haystack.contains(it) }
        }
        val candidates = (matched.ifEmpty { all }).take(80)
        onProgress(if (matched.isNotEmpty()) "Found ${matched.size} matching local songs." else "No exact genre match in library — using ${candidates.size} available songs.")
        val minEnergy = config.energy.minEnergy
        val analyses = database.songAnalyses(
            candidates.map { it.song.id },
            SongAnalysisEntity.CURRENT_ANALYSIS_VERSION,
        ).associateBy { it.id }
        var ordered = if (minEnergy != null) {
            val energetic = candidates.filter { s ->
                analyses[s.song.id]?.let { energyFromBpm(it.bpm) >= minEnergy } == true
            }
            energetic.ifEmpty { candidates }
        } else candidates

        val analysisPairs = analyses.mapValues { (_, row) ->
            BeatGrid(row.bpm, row.anchorBeatMs, row.bpmConfidence) to
                MusicalKey(row.keyIndex, row.keyIsMinor, row.keyConfidence)
        }
        ordered = DjSetOrderer.order(ordered.map { it.song.id }, analysisPairs)
            .mapNotNull { id -> candidates.firstOrNull { it.song.id == id } }

        val estimatedCount = (config.duration.seconds ?: 3600L) / 210L
        return ordered.take(estimatedCount.coerceIn(1, 80).toInt()).map(Song::toMediaItem)
    }

    override suspend fun stop() {
        withContext(Dispatchers.Main) {
            runCatching { playerConnection.player.pause() }
            runCatching { playerConnection.player.seekTo(0) }
        }
    }

    override suspend fun pause() {
        withContext(Dispatchers.Main) { runCatching { playerConnection.player.pause() } }
    }

    override suspend fun resume() {
        withContext(Dispatchers.Main) { runCatching { playerConnection.player.play() } }
    }

    override suspend fun skipNext() {
        withContext(Dispatchers.Main) { runCatching { playerConnection.seekToNext() } }
    }

    private fun energyFromBpm(bpm: Float): Float = when {
        bpm <= 0f -> 0.5f
        bpm < 95f -> 0.35f
        bpm < 110f -> 0.55f
        bpm < 124f -> 0.72f
        bpm < 135f -> 0.85f
        else -> 0.95f
    }
}
