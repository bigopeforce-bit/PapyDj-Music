/**
 * PikaDJ Pro Remix Console built cleanly atop PikaMusic's Liquid Glass UI & Dual-Deck DSP.
 */

package com.nexamusic.music.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.rotate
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
import com.nexamusic.music.constants.RemixConsoleEnabledKey
import com.nexamusic.music.playback.dj.CrossfaderCurve
import com.nexamusic.music.playback.dj.DeckId
import com.nexamusic.music.playback.dj.DeckUiState
import com.nexamusic.music.playback.dj.DjEffectType
import com.nexamusic.music.playback.dj.DjSamplePad
import com.nexamusic.music.playback.dj.HotCuePoint
import com.nexamusic.music.ui.component.SymbolIcon
import com.nexamusic.music.ui.component.sf
import com.nexamusic.music.ui.component.shapes.ContinuousRoundedRectangle
import com.nexamusic.music.ui.ios.compat.AppTheme
import com.nexamusic.music.ui.ios.compat.Slider
import com.nexamusic.music.ui.ios.compat.Switch
import com.nexamusic.music.ui.ios.compat.Text
import com.nexamusic.music.ui.ios.foundation.IosTheme
import com.nexamusic.music.ui.screens.settings.SettingsPage
import com.nexamusic.music.ui.theme.AppleTokens
import com.nexamusic.music.utils.rememberPreference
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
    val (remixConsoleEnabled, onRemixConsoleEnabledChange) = rememberPreference(RemixConsoleEnabledKey, true)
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
            // Global Remix Console On/Off Switch
            GlassSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DJ Remix Console",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = IosTheme.colors.label,
                        )
                        Text(
                            text = if (remixConsoleEnabled) "Enabled across Home, Now Playing & Player Menu" else "Hidden from Home & Now Playing",
                            fontSize = 11.sp,
                            color = IosTheme.colors.secondaryLabel,
                        )
                    }
                    Switch(
                        checked = remixConsoleEnabled,
                        onCheckedChange = { enabled ->
                            onRemixConsoleEnabledChange(enabled)
                            if (!enabled) navController.navigateUp()
                        },
                    )
                }
            }

            // Master Action Strip: Mix Recorder + Hook Trim + AI Set
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val recColor = if (state.isRecording) AppleTokens.AccentRed else IosTheme.colors.secondarySystemFill
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(ContinuousRoundedRectangle(14.dp))
                        .background(recColor)
                        .clickable { controller.toggleRecording() }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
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
                                "STOP • ${formatClock(state.recordedMs)}"
                            } else {
                                "REC MIX"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (state.isRecording) Color.White else IosTheme.colors.label,
                            maxLines = 1,
                        )
                    }
                }

                SnapPill(
                    label = if (state.hookTrimEnabled) "HOOK ON" else "HOOK OFF",
                    active = state.hookTrimEnabled,
                    tint = IosTheme.colors.systemOrange,
                ) { controller.toggleHookTrim() }

                SnapPill(
                    label = "QUANTIZE",
                    active = state.quantizeEnabled,
                    tint = IosTheme.colors.systemGreen,
                ) { controller.toggleQuantize() }

                Box(
                    modifier = Modifier
                        .clip(ContinuousRoundedRectangle(14.dp))
                        .background(IosTheme.colors.systemPurple.copy(alpha = 0.22f))
                        .border(1.dp, IosTheme.colors.systemPurple.copy(alpha = 0.45f), ContinuousRoundedRectangle(14.dp))
                        .clickable { navController.navigate("ai_dj_set") }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = "AI Set",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = IosTheme.colors.label,
                    )
                }
            }

            // Harmonic Match + Next Drop Countdown + Split Cue + Auto-Sort Queue
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SnapPill(
                    label = if (state.splitCueEnabled) "SPLIT CUE ON" else "SPLIT CUE",
                    active = state.splitCueEnabled,
                    tint = IosTheme.colors.systemCyan,
                    modifier = Modifier.weight(1f),
                ) { controller.toggleSplitCue() }

                SnapPill(
                    label = "AUTO-SORT SET",
                    active = false,
                    tint = IosTheme.colors.systemPurple,
                    modifier = Modifier.weight(1f),
                ) { controller.sortQueueHarmonically() }
            }

            if (state.harmonicMatchLabel != null || state.nextDropCountdownSec != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    state.harmonicMatchLabel?.let {
                        Text(
                            text = it,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IosTheme.colors.systemPurple,
                        )
                    }
                    state.nextDropCountdownSec?.let { sec ->
                        Text(
                            text = "Next Drop in ${sec}s",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = IosTheme.colors.systemOrange,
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
                onBeatJump = { controller.beatJump(DeckId.A, it) },
                onNudge = { controller.nudgeDeck(DeckId.A, it) },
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
                onBeatJump = { controller.beatJump(DeckId.B, it) },
                onNudge = { controller.nudgeDeck(DeckId.B, it) },
                onLoadNext = { controller.loadNextFromQueue(DeckId.B) },
                onJumpHook = { controller.jumpToHook(DeckId.B) },
                onSyncBpm = { controller.syncBpm(DeckId.B) },
                onToggleLoop = { beats -> controller.toggleLoop(DeckId.B, beats) },
                onExitLoop = { controller.exitLoop(DeckId.B) },
                onHotCue = { slot -> controller.triggerOrSetHotCue(DeckId.B, slot) },
                onClearHotCue = { slot -> controller.clearHotCue(DeckId.B, slot) },
            )

            // Equal-Power Crossfader + Curve Card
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
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        CrossfaderCurve.entries.forEach { curve ->
                            SnapPill(
                                label = curve.label,
                                active = state.crossfaderCurve == curve,
                                tint = AppleTokens.AccentRed,
                            ) { controller.setCrossfaderCurve(curve) }
                        }
                    }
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
                        label = "DECK A (${(state.deckA.volume * 100).roundToInt()}%)",
                        active = state.crossfader <= -0.85f,
                        tint = IosTheme.colors.systemCyan,
                        modifier = Modifier.weight(1f),
                    ) { controller.setCrossfader(-1f) }
                    SnapPill(
                        label = "50/50",
                        active = kotlin.math.abs(state.crossfader) < 0.15f,
                        tint = AppleTokens.AccentRed,
                        modifier = Modifier.weight(0.75f),
                    ) { controller.setCrossfader(0f) }
                    SnapPill(
                        label = "DECK B (${(state.deckB.volume * 100).roundToInt()}%)",
                        active = state.crossfader >= 0.85f,
                        tint = IosTheme.colors.systemOrange,
                        modifier = Modifier.weight(1f),
                    ) { controller.setCrossfader(1f) }
                }
            }

            // Channel Strip: Stems / Vocal Suppression + EQ + Filter + Tempo + Key Lock + Live FX
            GlassSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "CHANNEL DSP, STEMS & FX",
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

                // Stem / Vocal Suppression + Mode pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SnapPill(
                        label = if (selectedDeckState.vocalSuppression > 0.5f) "INSTRUMENTAL ON" else "INST MODE",
                        active = selectedDeckState.vocalSuppression > 0.5f,
                        tint = IosTheme.colors.systemTeal,
                        modifier = Modifier.weight(1f),
                    ) { controller.toggleInstrumental(mixerDeck) }
                    SnapPill(
                        label = if (selectedDeckState.keyLock) "KEY LOCK ON" else "KEY LOCK",
                        active = selectedDeckState.keyLock,
                        tint = IosTheme.colors.systemPurple,
                        modifier = Modifier.weight(1f),
                    ) { controller.toggleKeyLock(mixerDeck) }
                    SnapPill(
                        label = if (selectedDeckState.slipMode) "SLIP ON" else "SLIP",
                        active = selectedDeckState.slipMode,
                        tint = IosTheme.colors.systemYellow,
                    ) { controller.toggleSlipMode(mixerDeck) }
                }

                DspSliderRow(
                    label = "VOCAL / ACAPELLA REDUCER",
                    valueText = "${(selectedDeckState.vocalSuppression * 100).roundToInt()}%",
                    value = selectedDeckState.vocalSuppression,
                    range = 0f..1f,
                    onReset = { controller.setVocalSuppression(mixerDeck, 0f) },
                    onValueChange = { controller.setVocalSuppression(mixerDeck, it) },
                )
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
                DspSliderRow(
                    label = "FX WET / DRY DEPTH",
                    valueText = "${(selectedDeckState.fxDepth * 100).roundToInt()}%",
                    value = selectedDeckState.fxDepth,
                    range = 0.15f..1f,
                    onReset = { controller.setFxDepth(mixerDeck, 0.5f) },
                    onValueChange = { controller.setFxDepth(mixerDeck, it) },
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

            // 8-Pad DJ Sampler / Soundboard
            GlassSectionCard {
                Text(
                    text = "8-PAD DJ SAMPLER",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = IosTheme.colors.secondaryLabel,
                )
                val rows = DjSamplePad.entries.chunked(4)
                rows.forEach { rowPads ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowPads.forEach { pad ->
                            SnapPill(
                                label = pad.label,
                                active = false,
                                tint = IosTheme.colors.systemCyan,
                                modifier = Modifier.weight(1f),
                            ) { controller.triggerSample(pad) }
                        }
                    }
                }
            }

            // Saved Mix History
            if (state.recordedMixes.isNotEmpty()) {
                GlassSectionCard {
                    Text(
                        text = "RECORDED MIXES (${state.recordedMixes.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = IosTheme.colors.secondaryLabel,
                    )
                    state.recordedMixes.take(6).forEach { mix ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mix.name,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = IosTheme.colors.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${mix.sizeKb} KB WAV",
                                    fontSize = 10.sp,
                                    color = IosTheme.colors.secondaryLabel,
                                )
                            }
                            SnapPill(label = "PLAY", active = false, tint = IosTheme.colors.systemGreen) {
                                controller.playSavedMix(mix.path)
                            }
                            SnapPill(label = "DEL", active = false, tint = AppleTokens.AccentRed) {
                                controller.deleteSavedMix(mix.path)
                            }
                        }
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeckCard(
    deck: DeckUiState,
    accentColor: Color,
    isMixerFocused: Boolean,
    onSelectMixer: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    onBeatJump: (Float) -> Unit,
    onNudge: (Float) -> Unit,
    onLoadNext: () -> Unit,
    onJumpHook: () -> Unit,
    onSyncBpm: () -> Unit,
    onToggleLoop: (Float) -> Unit,
    onExitLoop: () -> Unit,
    onHotCue: (Int) -> Unit,
    onClearHotCue: (Int) -> Unit,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "vinylSpin")
    val spinAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "vinylAngle",
    )

    GlassSectionCard(
        accentBorder = if (isMixerFocused) accentColor.copy(alpha = 0.7f) else null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { onSelectMixer() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Interactive Vinyl Jog Wheel Platter (drag horizontally to pitch bend / nudge)
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1A1A1E))
                    .border(2.dp, accentColor, CircleShape)
                    .pointerInput(deck.id) {
                        detectHorizontalDragGestures(
                            onDragEnd = { onNudge(0f) },
                            onDragCancel = { onNudge(0f) },
                        ) { _, dragAmount ->
                            onNudge((dragAmount / 80f).coerceIn(-0.06f, 0.06f))
                        }
                    }
                    .rotate(if (deck.isPlaying) spinAngle else 0f),
                contentAlignment = Alignment.Center,
            ) {
                if (!deck.artworkUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = deck.artworkUrl,
                        contentDescription = deck.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(34.dp).clip(CircleShape),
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

        // Interactive live waveform with Beat Grid ticks, loop band, cue pins & playhead
        WaveformDisplay(
            bars = deck.waveform,
            progress = if (deck.durationMs > 0L) (deck.positionMs.toFloat() / deck.durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
            durationMs = deck.durationMs,
            bpm = deck.bpm,
            anchorBeatMs = deck.anchorBeatMs,
            loopActive = deck.loopActive,
            loopStartMs = deck.loopStartMs,
            loopEndMs = deck.loopEndMs,
            hotCues = deck.hotCues,
            accentColor = accentColor,
            onSeekFraction = onSeekFraction,
        )

        // Beat Jump Strip (-4, -1, +1, +4 beats) + HOOK + SYNC + NEXT
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SnapPill(label = "-4B", active = false, tint = accentColor) { onBeatJump(-4f) }
            SnapPill(label = "+4B", active = false, tint = accentColor) { onBeatJump(4f) }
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
    bpm: Float,
    anchorBeatMs: Float,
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

            // Beat grid subtle vertical ticks every 4 beats
            if (bpm > 20f && durationMs > 0L) {
                val barMs = (60_000f / bpm) * 4f
                var t = anchorBeatMs
                while (t < durationMs.toFloat()) {
                    val gx = (t / durationMs.toFloat()).coerceIn(0f, 1f) * size.width
                    drawLine(
                        color = Color.White.copy(alpha = 0.08f),
                        start = Offset(gx, 0f),
                        end = Offset(gx, size.height),
                        strokeWidth = 1f,
                    )
                    t += barMs
                }
            }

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
