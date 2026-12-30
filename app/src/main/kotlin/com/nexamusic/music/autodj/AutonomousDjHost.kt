package com.nexamusic.music.autodj

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Boundary between this feature and PapyDj Music's existing music/DJ implementation.
 *
 * Implement this interface in the app module using AiDjSetBuilder, the real queue,
 * MusicService/Media3 player and existing DjEngine/Auto-DJ controls.
 */
interface AutonomousDjHost {
    val playback: StateFlow<AutonomousPlaybackSnapshot>

    /**
     * Discover, analyse, select and order tracks from authorised connected sources
     * and/or the local library. Must not fabricate tracks or bypass provider access.
     *
     * Emit human-readable progress messages. Return the number of playable tracks
     * actually queued. Throw a useful exception when no playable source is available.
     */
    suspend fun discoverSelectQueueAndStart(
        config: AutonomousDjConfig,
        onProgress: suspend (String) -> Unit
    ): Int

    suspend fun stop()
    suspend fun pause()
    suspend fun resume()
    suspend fun skipNext()
}

data class AutonomousPlaybackSnapshot(
    val isPlaying: Boolean = false,
    val currentTitle: String? = null,
    val currentArtist: String? = null,
    val nextTitle: String? = null,
    val status: String = "Ready"
)
