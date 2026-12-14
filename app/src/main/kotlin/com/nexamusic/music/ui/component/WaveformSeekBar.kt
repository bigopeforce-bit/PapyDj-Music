/**
 * NexaMusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.nexamusic.music.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.media3.common.Player
import com.nexamusic.music.data.settings.AppSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.floor
import kotlin.random.Random

/**
 * Deterministic pseudo-waveform: [count] bar heights in 0..1, stable for a given
 * [seed] (e.g. a song's mediaId hash) so every play of the same song draws the
 * same shape. Not real amplitude data — a synthetic SoundCloud-style envelope.
 */
fun waveformBars(seed: Int, count: Int): FloatArray {
    val rnd = Random(seed)
    var prev = 0.5f
    return FloatArray(count) {
        // Random-walk so neighbouring bars relate (reads like audio, not white noise).
        prev = (prev + (rnd.nextFloat() - 0.5f) * 0.6f).coerceIn(0.12f, 1f)
        prev
    }
}

/**
 * A scrolling waveform that stays centered on the current playback position.
 * Shows only a fixed [visibleBars] window — bars scroll as the song plays.
 * Both edges fade out progressively via a horizontal alpha mask, so bars
 * dissolve into the background instead of popping in and out.
 * Bars are rounded pill shape.
 */
@Composable
fun ScrollingWaveformSeekBar(
    progress: () -> Float,
    onSeek: (Float) -> Unit,
    playedColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    totalBars: Int = 80,
    visibleBars: Int = 18,
    seed: Int = 0,
    edgeFade: Float = 0.22f,
) {
    val heights = remember(seed, totalBars) { waveformBars(seed, totalBars) }
    var dragOffset by remember { mutableStateOf<Float?>(null) }

    Canvas(
        modifier = modifier
            // Offscreen layer + DstIn gradient = progressive fade on both sides.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.horizontalGradient(
                        0f to Color.Transparent,
                        edgeFade to Color.Black,
                        1f - edgeFade to Color.Black,
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            .pointerInput(Unit) {
                detectTapGestures { o ->
                    val frac = (o.x / size.width).coerceIn(0f, 1f)
                    val shift = (frac - 0.5f) * visibleBars / totalBars
                    onSeek(((dragOffset ?: progress()) + shift).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o ->
                        val frac = (o.x / size.width).coerceIn(0f, 1f)
                        dragOffset = ((dragOffset ?: progress()) + (frac - 0.5f) * visibleBars / totalBars).coerceIn(0f, 1f)
                    },
                    onDragEnd = { dragOffset?.let(onSeek); dragOffset = null },
                    onDragCancel = { dragOffset = null },
                ) { change, _ ->
                    val delta = -change.previousPosition.x + change.position.x
                    val shiftPerPx = visibleBars.toFloat() / totalBars / size.width
                    dragOffset = ((dragOffset ?: progress()) + delta * shiftPerPx).coerceIn(0f, 1f)
                }
            }
    ) {
        val n = heights.size
        if (n == 0 || size.width <= 0f || size.height <= 0f) return@Canvas

        val currentProgress = (dragOffset ?: progress()).coerceIn(0f, 1f)
        val hookRange = AppSettings.hookPlayWindow.value?.fractionRange
        val midY = size.height / 2f
        val minH = size.height * 0.15f

        // One fixed-width slot per visible bar. Bars are positioned from a
        // FRACTIONAL first index, so the window glides continuously instead of
        // jumping a whole bar at a time — that snapping is what read as lag.
        val slot = size.width / visibleBars
        val barWidth = slot * 0.55f
        val centerBar = currentProgress * (n - 1)
        val firstBar = centerBar - visibleBars / 2f
        val startIndex = floor(firstBar).toInt()
        val maxIdx = (n - 1).coerceAtLeast(1)

        if (hookRange != null) {
            val hookStartX = ((hookRange.start * maxIdx - firstBar) * slot + slot / 2f)
            val hookEndX = ((hookRange.endInclusive * maxIdx - firstBar) * slot + slot / 2f)
            val visibleFrom = hookStartX.coerceIn(0f, size.width)
            val visibleTo = hookEndX.coerceIn(0f, size.width)
            if (visibleTo > visibleFrom) {
                drawRoundRect(
                    color = playedColor.copy(alpha = 0.14f),
                    topLeft = Offset(visibleFrom, midY - size.height * 0.48f),
                    size = Size(visibleTo - visibleFrom, size.height * 0.96f),
                    cornerRadius = CornerRadius(4f, 4f),
                )
            }
            if (hookStartX in -slot..(size.width + slot)) {
                drawLine(playedColor, Offset(hookStartX, 2f), Offset(hookStartX, size.height - 2f), 2f, StrokeCap.Round)
            }
            if (hookEndX in -slot..(size.width + slot)) {
                drawLine(playedColor, Offset(hookEndX, 2f), Offset(hookEndX, size.height - 2f), 2f, StrokeCap.Round)
            }
        }

        for (i in startIndex..(startIndex + visibleBars + 1)) {
            if (i < 0 || i >= n) continue

            val x = (i - firstBar) * slot + slot / 2f
            if (x < -slot || x > size.width + slot) continue

            val barFrac = i.toFloat() / maxIdx
            val inHook = hookRange != null && barFrac in hookRange
            val scale = if (inHook) 0.94f else if (hookRange != null) 0.78f else 0.9f
            val h = (heights[i] * size.height * scale).coerceAtLeast(minH)
            val color = when {
                i <= centerBar -> playedColor
                inHook -> lerpColor(trackColor, playedColor, 0.58f)
                hookRange != null -> trackColor.copy(alpha = trackColor.alpha * 0.55f)
                else -> trackColor
            }

            drawRoundRect(
                color = color,
                topLeft = Offset(x - barWidth / 2f, midY - h / 2f),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}

/**
 * Playback position as a 0..1 fraction, read straight off the player's clock.
 * Backed by a float state, so callers that read it
 * inside a draw lambda repaint without recomposing.
 *
 * Polled, not per-frame: a withFrameMillis loop kept the whole app — and the glass
 * behind the floating tab bar — redrawing at display rate for as long as music played,
 * to move a bar by fractions of a pixel. At 100ms a full-width bar steps about half a
 * pixel, which still reads as gliding. Writing an unchanged float doesn't invalidate.
 */
@Composable
fun rememberPlaybackFraction(player: Player, isPlaying: Boolean): State<Float> {
    val fraction = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(player, isPlaying) {
        val interval = if (isPlaying) PlayingPollIntervalMs else PausedPollIntervalMs
        while (isActive) {
            val duration = player.duration
            fraction.floatValue = if (duration > 0L) {
                (player.currentPosition.toFloat() / duration).coerceIn(0f, 1f)
            } else {
                0f
            }
            delay(interval)
        }
    }
    return fraction
}

private const val PlayingPollIntervalMs = 100L

/** Slow enough to keep the app idle, fast enough that a scrub while paused tracks. */
private const val PausedPollIntervalMs = 250L
