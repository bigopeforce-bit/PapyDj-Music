package com.nexamusic.music.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexamusic.music.LocalPlayerConnection
import com.nexamusic.music.lyrics.LyricsUtils.parseLyrics
import com.nexamusic.music.ui.ios.compat.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
fun LyricsOnlyPipOverlay(
    modifier: Modifier = Modifier,
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val currentLyrics by playerConnection.currentLyrics.collectAsState(initial = null)
    val isPlaying by playerConnection.isPlaying.collectAsState()
    var position by remember { mutableLongStateOf(playerConnection.player.currentPosition) }

    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        while (isActive) {
            position = playerConnection.player.currentPosition
            delay(500)
        }
    }

    val entries = remember(currentLyrics?.lyrics) {
        val raw = currentLyrics?.lyrics?.trim().orEmpty()
        if (raw.isBlank()) emptyList() else runCatching { parseLyrics(raw) }.getOrDefault(emptyList())
    }

    val currentIndex = remember(entries, position) {
        if (entries.isEmpty()) -1
        else entries.indexOfLast { it.time <= position }.coerceAtLeast(0)
    }
    val current = entries.getOrNull(currentIndex)?.text?.trim().orEmpty()
    val next = entries.getOrNull(currentIndex + 1)?.text?.trim().orEmpty()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (current.isNotBlank() || next.isNotBlank()) {
                if (current.isNotBlank()) {
                    Text(
                        text = current,
                        color = Color.White,
                        fontSize = 18.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                    )
                }
                if (next.isNotBlank() && next != current) {
                    Text(
                        text = next,
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                }
            } else {
                Text(
                    text = "♪",
                    color = Color.White.copy(alpha = 0.35f),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
