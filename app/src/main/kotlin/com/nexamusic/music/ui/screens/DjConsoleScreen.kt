/**
 * PikaDJ Pro Remix Console built cleanly atop PikaMusic's Liquid Glass UI & Dual-Deck DSP.
 */

package com.nexamusic.music.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.nexamusic.music.LocalPlayerConnection
import com.nexamusic.music.playback.dj.DeckId
import com.nexamusic.music.playback.dj.DeckUiState
import com.nexamusic.music.playback.dj.DjEffectType
import com.nexamusic.music.playback.dj.HotCuePoint
import com.nexamusic.music.ui.component.SymbolIcon
import com.nexamusic.music.ui.component.sf
import com.nexamusic.music.ui.component.shapes.ContinuousRoundedRectangle
import com.nexamusic.music.ui.ios.compat.AppTheme
import com.nexamusic.music.ui.ios.compat.Slider
import com.nexamusic.music.ui.ios.compat.Text
import com.nexamusic.music.ui.ios.foundation.IosTheme
import com.nexamusic.music.ui.screens.settings.SettingsPage
import com.nexamusic.music.ui.theme.AppleTokens
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DjConsoleScreen(
    navController: NavController,
    @Suppress("UNUSED_PARAMETER") scrollBehavior: TopAppBarScrollBehavior,
) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val controller = remember(playerConnection) { playerConnection.djRemixController }
    val state by controller.state.collectAsStateWithLifecycle()
    var mixerDeck by remember { mutableStateOf(DeckId.A) }

    DisposableEffect(controller) {
        controller.setConsoleOpen(true)
        onDispose { controller.setConsoleOpen(false) }
    }

    val selectedDeckState = if (mixerDeck == DeckId.A) state.deckA else state.deckB

    SettingsPage(
        navController = navController,
        title = "DJ Remix Console",
        pageColor = AppTheme.colorScheme.background,
        horizontalPadding = 16.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Top bar: WAV Mix Recorder + AI DJ Set generator shortcut
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val recColor = if (state.isRecording) AppleTokens.AccentRed else IosTheme.colors.secondarySystemFill
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(ContinuousRoundedRectangle(14.dp))
                        .background(recColor)
                        .clickable { controller.toggleRecording() }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (state.isRecording) 10.dp else 12.dp)
                                .clip(ContinuousRoundedRectangle(if (state.isRecording) 2.dp else 6.dp))
                                .background(if (state.isRecording) Color.White else AppleTokens.AccentRed),
                        )
                        Text(
                            text = if (state.isRecording) {
                                "STOP REC • ${formatClock(state.recordedMs)}"
                            } else {
                                "RECORD WAV MIX"
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (state.isRecording) Color.White else IosTheme.colors.label,
                            maxLines = 1,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(ContinuousRoundedRectangle(14.dp))
                        .background(
                            if (state.hookTrimEnabled) IosTheme.colors.systemOrange.copy(alpha = 0.25f)
                            else IosTheme.colors.secondarySystemFill
                        )
                        .border(
                            1.dp,
                            if (state.hookTrimEnabled) IosTheme.colors.systemOrange else Color.White.copy(alpha = 0.1f),
                            ContinuousRoundedRectangle(14.dp)
                        )
                        .clickable { controller.toggleHookTrim() }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = if (state.hookTrimEnabled) "HOOK ON" else "HOOK OFF",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (state.hookTrimEnabled) IosTheme.colors.systemOrange else IosTheme.colors.secondaryLabel,
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(ContinuousRoundedRectangle(14.dp))
                        .background(IosTheme.colors.systemPurple.copy(alpha = 0.22f))
                        .border(1.dp, IosTheme.colors.systemPurple.copy(alpha = 0.45f), ContinuousRoundedRectangle(14.dp))
                        .clickable { navController.navigate("ai_dj_set") }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SymbolIcon(
                            symbol = sf("slider.horizontal.3"),
                            contentDescription = "AI DJ Set",
                            tint = IosTheme.colors.systemPurple,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "AI Set",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IosTheme.colors.label,
                        )
                    }
                }
            }

            state.lastSavedMixPath?.takeIf { !state.isRecording }?.let { saved ->
                Text(
                    text = "Saved mix: $saved",
                    fontSize = 11.sp,
                    color = IosTheme.colors.systemGreen,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Dual Decks A & B
            DeckCard(
                deck = state.deckA,
                accentColor = IosTheme.colors.systemCyan,
                isMixerFocused = mixerDeck == DeckId.A,
                onSelectMixer = { mixerDeck = DeckId.A },
                onPlayPause = { controller.togglePlayPause(DeckId.A) },
                onSeekFraction = { controller.seekToFraction(DeckId.A, it) },
                onSeekBy = { controller.seekBy(DeckId.A, it) },
                onLoadNext = { controller.loadNextFromQueue(DeckId.A) },
                onJumpHook = { controller.jumpToHook(DeckId.A) },
                onSyncBpm = { controller.syncBpm(DeckId.A) },
                onToggleLoop = { beats -> controller.toggleLoop(DeckId.A, beats) },
                onExitLoop = { controller.exitLoop(DeckId.A) },
                onHotCue = { slot -> controller.triggerOrSetHotCue(DeckId.A, slot) },
                onClearHotCue = { slot -> controller.clearHotCue(DeckId.A, slot) },
            )

            DeckCard(
                deck = state.deckB,
                accentColor = IosTheme.colors.systemOrange,
                isMixerFocused = mixerDeck == DeckId.B,
                onSelectMixer = { mixerDeck = DeckId.B },
                onPlayPause = { controller.togglePlayPause(DeckId.B) },
                onSeekFraction = { controller.seekToFraction(DeckId.B, it) },
                onSeekBy = { controller.seekBy(DeckId.B, it) },
                onLoadNext = { controller.loadNextFromQueue(DeckId.B) },
                onJumpHook = { controller.jumpToHook(DeckId.B) },
                onSyncBpm = { controller.syncBpm(DeckId.B) },
                onToggleLoop = { beats -> controller.toggleLoop(DeckId.B, beats) },
                onExitLoop = { controller.exitLoop(DeckId.B) },
                onHotCue = { slot -> controller.triggerOrSetHotCue(DeckId.B, slot) },
                onClearHotCue = { slot -> controller.clearHotCue(DeckId.B, slot) },
            )

            // Equal-Power Crossfader Card
            GlassSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "CROSSFADER",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = IosTheme.colors.secondaryLabel,
                    )
                    Text(
                        text = "A ${(state.deckA.volume * 100).roundToInt()}%  •  B ${(state.deckB.volume * 100).roundToInt()}%",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = IosTheme.colors.label,
                    )
                }
                Slider(
                    value = state.crossfader,
                    onValueChange = { controller.setCrossfader(it) },
                    valueRange = -1f..1f,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SnapPill(
                        label = "DECK A",
                        active = state.crossfader <= -0.85f,
                        tint = IosTheme.colors.systemCyan,
                        modifier = Modifier.weight(1f),
                    ) { controller.setCrossfader(-1f) }
                    SnapPill(
                        label = "50/50 BLEND",
                        active = kotlin.math.abs(state.crossfader) < 0.15f,
                        tint = AppleTokens.AccentRed,
                        modifier = Modifier.weight(1f),
                    ) { controller.setCrossfader(0f) }
                    SnapPill(
                        label = "DECK B",
                        active = state.crossfader >= 0.85f,
                        tint = IosTheme.colors.systemOrange,
                        modifier = Modifier.weight(1f),
                    ) { controller.setCrossfader(1f) }
                }
            }

            // Channel Strip: EQ + Filter + Tempo + Live FX for selected Deck
            GlassSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "CHANNEL DSP & FX",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = IosTheme.colors.secondaryLabel,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SnapPill(
                            label = "Deck A",
                            active = mixerDeck == DeckId.A,
                            tint = IosTheme.colors.systemCyan,
                        ) { mixerDeck = DeckId.A }
                        SnapPill(
                            label = "Deck B",
                            active = mixerDeck == DeckId.B,
                            tint = IosTheme.colors.systemOrange,
                        ) { mixerDeck = DeckId.B }
                    }
                }

                DspSliderRow(
                    label = "LOW EQ (120Hz)",
                    valueText = "${signedDb(selectedDeckState.eqLowDb)} dB",
                    value = selectedDeckState.eqLowDb,
                    range = -12f..6f,
                    onReset = { controller.setEq(mixerDeck, 0f, selectedDeckState.eqMidDb, selectedDeckState.eqHighDb) },
                    onValueChange = { controller.setEq(mixerDeck, it, selectedDeckState.eqMidDb, selectedDeckState.eqHighDb) },
                )
                DspSliderRow(
                    label = "MID EQ (1kHz)",
                    valueText = "${signedDb(selectedDeckState.eqMidDb)} dB",
                    value = selectedDeckState.eqMidDb,
                    range = -12f..6f,
                    onReset = { controller.setEq(mixerDeck, selectedDeckState.eqLowDb, 0f, selectedDeckState.eqHighDb) },
                    onValueChange = { controller.setEq(mixerDeck, selectedDeckState.eqLowDb, it, selectedDeckState.eqHighDb) },
                )
                DspSliderRow(
                    label = "HIGH EQ (8.5kHz)",
                    valueText = "${signedDb(selectedDeckState.eqHighDb)} dB",
                    value = selectedDeckState.eqHighDb,
                    range = -12f..6f,
                    onReset = { controller.setEq(mixerDeck, selectedDeckState.eqLowDb, selectedDeckState.eqMidDb, 0f) },
                    onValueChange = { controller.setEq(mixerDeck, selectedDeckState.eqLowDb, selectedDeckState.eqMidDb, it) },
                )
                DspSliderRow(
                    label = "SWEEP FILTER",
                    valueText = when {
                        selectedDeckState.filterPosition < -0.05f -> "LPF ${(-selectedDeckState.filterPosition * 100).roundToInt()}%"
                        selectedDeckState.filterPosition > 0.05f -> "HPF ${(selectedDeckState.filterPosition * 100).roundToInt()}%"
                        else -> "FLAT"
                    },
                    value = selectedDeckState.filterPosition,
                    range = -1f..1f,
                    onReset = { controller.setFilter(mixerDeck, 0f) },
                    onValueChange = { controller.setFilter(mixerDeck, it) },
                )
                DspSliderRow(
                    label = "TEMPO / PITCH",
                    valueText = "${(selectedDeckState.tempoRatio * 100).roundToInt()}%",
                    value = selectedDeckState.tempoRatio,
                    range = 0.85f..1.15f,
                    onReset = { controller.setTempo(mixerDeck, 1f) },
                    onValueChange = { controller.setTempo(mixerDeck, it) },
                )

                Text(
                    text = "LIVE PERFORMANCE FX",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = IosTheme.colors.secondaryLabel,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val fxItems = listOf(
                        DjEffectType.REVERB to "HALL REVERB",
                        DjEffectType.DELAY to "PING DELAY",
                        DjEffectType.ECHO_FREEZE to "ECHO FREEZE",
                        DjEffectType.TAPE_STOP to "TAPE STOP",
                    )
                    fxItems.forEach { (fx, label) ->
                        val active = fx in selectedDeckState.activeEffects
                        SnapPill(
                            label = label,
                            active = active,
                            tint = AppleTokens.AccentRed,
                        ) { controller.toggleEffect(mixerDeck, fx) }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassSectionCard(
    accentBorder: Color? = null,
    content: @Composable () -> Unit,
) {
    val shape = ContinuousRoundedRectangle(18.dp)
    val borderColor = accentBorder ?: Color.White.copy(alpha = 0.12f)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(IosTheme.colors.secondarySystemGroupedBackground.copy(alpha = 0.88f))
            .border(1.dp, borderColor, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun DeckCard(
    deck: DeckUiState,
    accentColor: Color,
    isMixerFocused: Boolean,
    onSelectMixer: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    onSeekBy: (Long) -> Unit,
    onLoadNext: () -> Unit,
    onJumpHook: () -> Unit,
    onSyncBpm: () -> Unit,
    onToggleLoop: (Float) -> Unit,
    onExitLoop: () -> Unit,
    onHotCue: (Int) -> Unit,
    onClearHotCue: (Int) -> Unit,
) {
    GlassSectionCard(
        accentBorder = if (isMixerFocused) accentColor.copy(alpha = 0.7f) else null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { onSelectMixer() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(ContinuousRoundedRectangle(10.dp))
                    .background(accentColor.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                if (!deck.artworkUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = deck.artworkUrl,
                        contentDescription = deck.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        text = deck.id.name,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        color = accentColor,
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "DECK ${deck.id.name}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                    )
                    if (deck.bpm > 0f) {
                        val effectiveBpm = deck.bpm * deck.tempoRatio
                        Text(
                            text = "${(effectiveBpm * 10f).roundToInt() / 10f} BPM",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IosTheme.colors.label,
                        )
                    }
                    deck.camelotKey?.let { key ->
                        Text(
                            text = key,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IosTheme.colors.systemPurple,
                        )
                    }
                }
                Text(
                    text = deck.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = IosTheme.colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${deck.artist} • ${formatClock(deck.positionMs)} / ${formatClock(deck.durationMs)}",
                    fontSize = 12.sp,
                    color = IosTheme.colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(ContinuousRoundedRectangle(21.dp))
                    .background(accentColor)
                    .clickable { onPlayPause() },
                contentAlignment = Alignment.Center,
            ) {
                SymbolIcon(
                    symbol = sf(if (deck.isPlaying) "pause.fill" else "play.fill"),
                    contentDescription = if (deck.isPlaying) "Pause" else "Play",
                    tint = Color.Black,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // Interactive live waveform with loop band, cue pins & beat grid
        WaveformDisplay(
            bars = deck.waveform,
            progress = if (deck.durationMs > 0L) (deck.positionMs.toFloat() / deck.durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
            durationMs = deck.durationMs,
            loopActive = deck.loopActive,
            loopStartMs = deck.loopStartMs,
            loopEndMs = deck.loopEndMs,
            hotCues = deck.hotCues,
            accentColor = accentColor,
            onSeekFraction = onSeekFraction,
        )

        // Transport + Load + Sync strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SnapPill(label = "-10s", active = false, tint = accentColor) { onSeekBy(-10_000L) }
            SnapPill(label = "+10s", active = false, tint = accentColor) { onSeekBy(10_000L) }
            SnapPill(label = "HOOK", active = false, tint = IosTheme.colors.systemOrange) { onJumpHook() }
            SnapPill(label = "SYNC", active = kotlin.math.abs(deck.tempoRatio - 1f) > 0.005f, tint = accentColor, modifier = Modifier.weight(1f)) {
                onSyncBpm()
            }
            SnapPill(label = "NEXT", active = false, tint = accentColor, modifier = Modifier.weight(1f)) {
                onLoadNext()
            }
        }

        // Beat-Quantized Loops
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "LOOP",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = IosTheme.colors.secondaryLabel,
                modifier = Modifier.width(38.dp),
            )
            listOf(0.5f to "1/2", 1f to "1", 2f to "2", 4f to "4", 8f to "8").forEach { (beats, label) ->
                val active = deck.loopActive && kotlin.math.abs(deck.loopBeats - beats) < 0.05f
                SnapPill(
                    label = label,
                    active = active,
                    tint = IosTheme.colors.systemGreen,
                    modifier = Modifier.weight(1f),
                ) { onToggleLoop(beats) }
            }
            SnapPill(
                label = "EXIT",
                active = false,
                tint = AppleTokens.AccentRed,
            ) { onExitLoop() }
        }

        // 4 Hot Cue Pads (tap to set/jump, long press to clear)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val cueColors = listOf(
                IosTheme.colors.systemRed,
                IosTheme.colors.systemYellow,
                IosTheme.colors.systemGreen,
                IosTheme.colors.systemPurple,
            )
            for (slot in 0..3) {
                val cue = deck.hotCues.getOrNull(slot)
                val padColor = cueColors[slot]
                val shape = ContinuousRoundedRectangle(10.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(if (cue != null) padColor.copy(alpha = 0.25f) else IosTheme.colors.tertiarySystemFill)
                        .border(1.dp, if (cue != null) padColor else Color.White.copy(alpha = 0.08f), shape)
                        .combinedClickable(
                            onClick = { onHotCue(slot) },
                            onLongClick = { onClearHotCue(slot) },
                        )
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = cue?.label ?: "CUE ${slot + 1}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (cue != null) padColor else IosTheme.colors.secondaryLabel,
                        )
                        Text(
                            text = if (cue != null) formatClock(cue.positionMs) else "Tap Set",
                            fontSize = 9.sp,
                            color = IosTheme.colors.tertiaryLabel,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WaveformDisplay(
    bars: List<Float>,
    progress: Float,
    durationMs: Long,
    loopActive: Boolean,
    loopStartMs: Long,
    loopEndMs: Long,
    hotCues: List<HotCuePoint?>,
    accentColor: Color,
    onSeekFraction: (Float) -> Unit,
) {
    val unplayedColor = IosTheme.colors.tertiarySystemFill
    val loopBandColor = IosTheme.colors.systemGreen.copy(alpha = 0.25f)
    val cueColors = listOf(
        IosTheme.colors.systemRed,
        IosTheme.colors.systemYellow,
        IosTheme.colors.systemGreen,
        IosTheme.colors.systemPurple,
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(ContinuousRoundedRectangle(12.dp))
            .background(Color.Black.copy(alpha = 0.28f))
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    onSeekFraction(frac)
                }
            }
            .padding(horizontal = 6.dp, vertical = 6.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val count = bars.size.coerceAtLeast(1)
            val stepW = size.width / count
            val barW = (stepW * 0.62f).coerceAtLeast(2f)

            // Active loop shaded bracket
            if (loopActive && durationMs > 0L) {
                val startX = (loopStartMs.toFloat() / durationMs).coerceIn(0f, 1f) * size.width
                val endX = (loopEndMs.toFloat() / durationMs).coerceIn(0f, 1f) * size.width
                if (endX > startX) {
                    drawRoundRect(
                        color = loopBandColor,
                        topLeft = Offset(startX, 0f),
                        size = Size(endX - startX, size.height),
                        cornerRadius = CornerRadius(6f, 6f),
                    )
                }
            }

            bars.forEachIndexed { idx, amp ->
                val barFrac = idx.toFloat() / count
                val barH = (size.height * amp.coerceIn(0.14f, 1f))
                val top = (size.height - barH) * 0.5f
                val color = if (barFrac <= progress) accentColor else unplayedColor
                drawRoundRect(
                    color = color,
                    topLeft = Offset(idx * stepW, top),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
                )
            }

            // Hot Cue vertical pins
            if (durationMs > 0L) {
                hotCues.forEachIndexed { slot, cue ->
                    if (cue != null) {
                        val cueX = (cue.positionMs.toFloat() / durationMs).coerceIn(0f, 1f) * size.width
                        drawLine(
                            color = cueColors[slot % cueColors.size],
                            start = Offset(cueX, 0f),
                            end = Offset(cueX, size.height),
                            strokeWidth = 3f,
                        )
                    }
                }
            }

            // Playhead needle
            val playX = progress * size.width
            drawLine(
                brush = Brush.verticalGradient(listOf(Color.White, accentColor)),
                start = Offset(playX, 0f),
                end = Offset(playX, size.height),
                strokeWidth = 3.5f,
            )
        }
    }
}

@Composable
private fun DspSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onReset: () -> Unit,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = IosTheme.colors.secondaryLabel,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = valueText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = IosTheme.colors.label,
                )
                Text(
                    text = "RESET",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = AppleTokens.AccentRed,
                    modifier = Modifier
                        .clip(ContinuousRoundedRectangle(6.dp))
                        .clickable { onReset() }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SnapPill(
    label: String,
    active: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = ContinuousRoundedRectangle(10.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (active) tint.copy(alpha = 0.28f) else IosTheme.colors.tertiarySystemFill)
            .border(1.dp, if (active) tint else Color.White.copy(alpha = 0.08f), shape)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (active) tint else IosTheme.colors.label,
            maxLines = 1,
        )
    }
}

private fun formatClock(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    val mins = sec / 60L
    val rem = sec % 60L
    return "%d:%02d".format(mins, rem)
}

private fun signedDb(db: Float): String {
    val rounded = (db * 10f).roundToInt() / 10f
    return if (rounded > 0f) "+$rounded" else "$rounded"
}
