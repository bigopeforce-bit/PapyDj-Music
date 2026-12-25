/**
 * NexaMusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.nexamusic.music.ui.screens.tv

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.nexamusic.music.BuildConfig
import com.nexamusic.music.LocalPlayerConnection
import com.nexamusic.music.R
import com.nexamusic.music.constants.EnableGoogleCastKey
import com.nexamusic.music.db.entities.LyricsEntity
import com.nexamusic.music.lyrics.LyricsEntry
import com.nexamusic.music.lyrics.LyricsUtils.parseLyrics
import com.nexamusic.music.ui.component.CastButton
import com.nexamusic.music.ui.component.SymbolIcon
import com.nexamusic.music.ui.component.sf
import com.nexamusic.music.ui.theme.AppleTokens
import com.nexamusic.music.utils.rememberPreference
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val TvBackground = Color(0xFF050505)
private val TvGold = AppleTokens.AccentGold
private val TvMetallicGold = AppleTokens.MetallicGold

/**
 * Big-screen synced lyrics view for TVs, projectors and screen mirroring (Smart View /
 * Cast screen). Keeps the phone's music playback running and displays large, live
 * synced lyrics plus artwork and transport controls. Google Cast playback can be
 * started from the same screen when available.
 */
@Composable
fun TvLyricsScreen(navController: NavController) {
    val context = LocalContext.current
    val playerConnection = LocalPlayerConnection.current ?: return
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val lyricsEntity by playerConnection.currentLyrics.collectAsStateWithLifecycle(initialValue = null)
    val localIsPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    val castHandler = playerConnection.service.castConnectionHandler
    val isCasting by castHandler?.isCasting?.collectAsStateWithLifecycle(initialValue = false)
        ?: remember { mutableStateOf(false) }
    val castIsPlaying by castHandler?.castIsPlaying?.collectAsStateWithLifecycle(initialValue = false)
        ?: remember { mutableStateOf(false) }
    val castPosition by castHandler?.castPosition?.collectAsStateWithLifecycle(initialValue = 0L)
        ?: remember { mutableLongStateOf(0L) }
    val castDuration by castHandler?.castDuration?.collectAsStateWithLifecycle(initialValue = 0L)
        ?: remember { mutableLongStateOf(0L) }
    val isPlaying = if (isCasting) castIsPlaying else localIsPlaying
    val (enableGoogleCast) = rememberPreference(EnableGoogleCastKey, defaultValue = true)

    DisposableEffect(Unit) {
        val activity = context as? Activity
        val originalOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        val window = activity?.window
        var insetsController: WindowInsetsControllerCompat? = null
        if (window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            insetsController = WindowInsetsControllerCompat(window, window.decorView)
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            activity?.requestedOrientation = originalOrientation
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                insetsController?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    BackHandler { navController.popBackStack() }

    var localPosition by remember { mutableLongStateOf(playerConnection.player.currentPosition) }
    LaunchedEffect(isPlaying, isCasting) {
        while (isActive) {
            if (!isCasting) localPosition = playerConnection.player.currentPosition
            delay(200)
        }
    }

    val effectivePosition = if (isCasting) castPosition else localPosition
    val duration = (if (isCasting) castDuration else playerConnection.player.duration).coerceAtLeast(0L)
    val seekTo: (Long) -> Unit = { target ->
        if (isCasting) castHandler?.seekTo(target) else playerConnection.player.seekTo(target)
    }
    val rawLyrics = remember(lyricsEntity) { lyricsEntity?.lyrics?.trim() }
    val isTimestamped = rawLyrics?.startsWith("[") == true
    val entries = remember(rawLyrics) {
        if (rawLyrics.isNullOrBlank() || rawLyrics == LyricsEntity.LYRICS_NOT_FOUND) {
            emptyList()
        } else if (isTimestamped) {
            runCatching { parseLyrics(rawLyrics) }.getOrDefault(emptyList())
        } else {
            rawLyrics.lineSequence()
                .filter { it.isNotBlank() }
                .map { LyricsEntry(0L, it.trim()) }
                .toList()
        }
    }
    val activeIndex = remember(entries, effectivePosition) {
        if (!isTimestamped || entries.isEmpty()) -1
        else entries.indexOfLast { it.time <= effectivePosition }.coerceAtLeast(0)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        TvMetallicGold.copy(alpha = 0.14f),
                        Color(0xFF141008).copy(alpha = 0.55f),
                        TvBackground,
                    ),
                ),
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 28.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                IconButton(onClick = { navController.popBackStack() }) {
                    SymbolIcon(
                        symbol = sf("arrow.left"),
                        contentDescription = "Exit TV Lyrics Mode",
                        tint = Color.White,
                        size = 24.dp,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = mediaMetadata?.title.orEmpty(),
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = mediaMetadata?.artists?.joinToString(", ") { it.name }.orEmpty(),
                        color = TvGold.copy(alpha = 0.85f),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (BuildConfig.CAST_AVAILABLE && enableGoogleCast) {
                    CastButton(
                        modifier = Modifier.size(48.dp),
                        tintColor = TvGold,
                    )
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
            ) {
                val landscape = maxWidth >= maxHeight
                if (landscape) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                    ) {
                        TvArtwork(
                            thumbnailUrl = mediaMetadata?.thumbnailUrl,
                            modifier = Modifier
                                .fillMaxHeight(0.86f)
                                .aspectRatio(1f),
                        )
                        TvLyricsBody(
                            rawLyrics = rawLyrics,
                            entries = entries,
                            isTimestamped = isTimestamped,
                            activeIndex = activeIndex,
                            onSeek = seekTo,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        TvArtwork(
                            thumbnailUrl = mediaMetadata?.thumbnailUrl,
                            modifier = Modifier
                                .fillMaxHeight(0.35f)
                                .aspectRatio(1f),
                        )
                        TvLyricsBody(
                            rawLyrics = rawLyrics,
                            entries = entries,
                            isTimestamped = isTimestamped,
                            activeIndex = activeIndex,
                            onSeek = seekTo,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Slider(
                    value = if (duration > 0L) effectivePosition.toFloat().coerceIn(0f, duration.toFloat()) else 0f,
                    onValueChange = { seekTo(it.toLong()) },
                    valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                    enabled = duration > 0L,
                    colors = SliderDefaults.colors(
                        activeTrackColor = TvGold,
                        thumbColor = TvGold,
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            if (isCasting) castHandler?.skipToPrevious()
                            else playerConnection.player.seekToPreviousMediaItem()
                        }
                    ) {
                        SymbolIcon(symbol = sf("backward.fill"), contentDescription = "Previous", tint = Color.White, size = 30.dp)
                    }
                    Spacer(Modifier.width(24.dp))
                    IconButton(
                        onClick = {
                            if (isCasting) {
                                if (isPlaying) castHandler?.pause() else castHandler?.play()
                            } else {
                                playerConnection.togglePlayPause()
                            }
                        }
                    ) {
                        SymbolIcon(
                            symbol = sf(if (isPlaying) "pause.fill" else "play.fill"),
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = TvGold,
                            size = 38.dp,
                        )
                    }
                    Spacer(Modifier.width(24.dp))
                    IconButton(
                        onClick = {
                            if (isCasting) castHandler?.skipToNext()
                            else playerConnection.player.seekToNextMediaItem()
                        }
                    ) {
                        SymbolIcon(symbol = sf("forward.fill"), contentDescription = "Next", tint = Color.White, size = 30.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TvArtwork(
    thumbnailUrl: String?,
    modifier: Modifier = Modifier,
) {
    AsyncImage(
        model = thumbnailUrl,
        contentDescription = "Album artwork",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF141414)),
    )
}

@Composable
private fun TvLyricsBody(
    rawLyrics: String?,
    entries: List<LyricsEntry>,
    isTimestamped: Boolean,
    activeIndex: Int,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        when {
            rawLyrics == null -> CircularProgressIndicator(color = TvGold)
            rawLyrics == LyricsEntity.LYRICS_NOT_FOUND ->
                Text(
                    text = stringResource(R.string.lyrics_not_found),
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 20.sp,
                    textAlign = TextAlign.Center,
                )
            entries.isEmpty() ->
                Text(
                    text = stringResource(R.string.lyrics_not_found),
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 20.sp,
                    textAlign = TextAlign.Center,
                )
            isTimestamped -> {
                val previous = entries.getOrNull(activeIndex - 1)
                val current = entries.getOrNull(activeIndex)
                val upcoming = entries.drop(activeIndex + 1).take(3)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    if (previous != null) {
                        TvLyricLine(
                            text = previous.text.trim(),
                            fontSize = 26.sp,
                            color = Color.White.copy(alpha = 0.28f),
                            onClick = { onSeek(previous.time) },
                        )
                    }
                    if (current != null) {
                        TvLyricLine(
                            text = current.text.trim(),
                            fontSize = 46.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            onClick = { onSeek(current.time) },
                        )
                    }
                    upcoming.forEachIndexed { index, entry ->
                        TvLyricLine(
                            text = entry.text.trim(),
                            fontSize = (30 - index * 3).sp,
                            color = if (index == 0) TvGold.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.38f),
                            onClick = { onSeek(entry.time) },
                        )
                    }
                }
            }
            else -> {
                // Static (non-timestamped) lyrics: show them without pretending to sync.
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    entries.take(8).forEach { entry ->
                        Text(
                            text = entry.text.trim(),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (entries.size > 8) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "…",
                            color = TvGold.copy(alpha = 0.6f),
                            fontSize = 24.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvLyricLine(
    text: String,
    fontSize: androidx.compose.ui.unit.TextUnit,
    color: Color,
    fontWeight: FontWeight = FontWeight.Medium,
    onClick: () -> Unit,
) {
    if (text.isBlank()) return
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        lineHeight = fontSize * 1.22f,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 2.dp),
    )
}
