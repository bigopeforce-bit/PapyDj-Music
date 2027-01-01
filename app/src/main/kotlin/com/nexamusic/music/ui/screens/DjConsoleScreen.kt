/**
 * PapyDj Music Pro Remix Console built cleanly atop PapyDj's Liquid Glass UI & Dual-Deck DSP.
 */

package com.nexamusic.music.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.nexamusic.music.LocalPlayerConnection
import com.nexamusic.music.R
import com.nexamusic.music.constants.HookFirstTrimEnabledKey
import com.nexamusic.music.constants.HookWindowSecondsKey
import com.nexamusic.music.constants.RemixConsoleEnabledKey
import com.nexamusic.music.data.settings.AppSettings
import com.nexamusic.music.playback.dj.CrossfaderCurve
import com.nexamusic.music.playback.dj.DeckId
import com.nexamusic.music.playback.dj.DeckUiState
import com.nexamusic.music.playback.dj.DjEffectType
import com.nexamusic.music.playback.dj.DjSamplePad
import com.nexamusic.music.playback.dj.HotCuePoint
import com.nexamusic.music.playback.dj.ai.DjAiMode
import com.nexamusic.music.playback.dj.ai.DjPersonality
import com.nexamusic.music.playback.dj.ai.EnergyCurvePreset
import com.nexamusic.music.playback.dj.ai.TransitionStylePref
import com.nexamusic.music.ui.component.SymbolIcon
import com.nexamusic.music.ui.component.sf
import com.nexamusic.music.ui.component.shapes.ContinuousRoundedRectangle
import com.nexamusic.music.ui.ios.compat.AppTheme
import com.nexamusic.music.ui.ios.compat.Slider
import com.nexamusic.music.ui.ios.compat.Switch
import com.nexamusic.music.ui.ios.compat.Text
import com.nexamusic.music.ui.ios.compat.OutlinedTextField
import com.nexamusic.music.ui.ios.foundation.IosTheme
import com.nexamusic.music.ui.screens.settings.SettingsPage
import com.nexamusic.music.ui.theme.AppleTokens
import com.nexamusic.music.utils.rememberPreference
import kotlin.math.abs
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
    val ai by controller.aiEngine.ui.collectAsStateWithLifecycle()
    val (remixConsoleEnabled, onRemixConsoleEnabledChange) = rememberPreference(RemixConsoleEnabledKey, true)
    val (hookTrimPref, onHookTrimPrefChange) = rememberPreference(HookFirstTrimEnabledKey, false)
    val (hookWindowSec, onHookWindowSecChange) = rememberPreference(HookWindowSecondsKey, 65)
    var mixerDeck by remember { mutableStateOf(DeckId.A) }
    var showQueueLoader by remember { mutableStateOf(false) }
    var aiCommand by remember { mutableStateOf("") }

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
            // Live PapyDj DJ artwork, shared with the startup animation.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.papydj_live_startup),
                    contentDescription = "PapyDj Music DJ console artwork",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            }
            // Global Remix Console On/Off Switch
            GlassSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DJ Remix Mode",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = IosTheme.colors.label,
                        )
                        Text(
                            text = if (remixConsoleEnabled) {
                                "ON: Hook-first playback & auto beat-mixing active"
                            } else {
                                "OFF: Normal full-song playback (shortcuts stay accessible)"
                            },
                            fontSize = 11.sp,
                            color = IosTheme.colors.secondaryLabel,
                        )
                    }
                    Switch(
                        checked = remixConsoleEnabled,
                        onCheckedChange = { enabled ->
                            onRemixConsoleEnabledChange(enabled)
                        },
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Hook Playback Time",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = IosTheme.colors.label,
                        )
                        Text(
                            text = if (hookWindowSec <= 0) "Full Song" else "${hookWindowSec}s",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = IosTheme.colors.systemOrange,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            45 to "45s",
                            65 to "65s",
                            85 to "85s",
                            105 to "105s",
                            0 to "Full",
                        ).forEach { (sec, label) ->
                            val selected = hookWindowSec == sec
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(ContinuousRoundedRectangle(10.dp))
                                    .background(
                                        if (selected) {
                                            IosTheme.colors.systemOrange.copy(alpha = 0.24f)
                                        } else {
                                            IosTheme.colors.secondarySystemFill
                                        },
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) IosTheme.colors.systemOrange else Color.Transparent,
                                        ContinuousRoundedRectangle(10.dp),
                                    )
                                    .clickable {
                                        onHookWindowSecChange(sec)
                                        AppSettings.hookWindowSeconds.intValue = sec
                                    }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) IosTheme.colors.systemOrange else IosTheme.colors.label,
                                )
                            }
                        }
                    }
                }
            }

            // AI DJ Control Panel (Autonomous + Assistant) — drives the real decks
            GlassSectionCard(accentBorder = AppleTokens.AccentGold.copy(alpha = 0.40f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AI DJ CONTROL", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = AppleTokens.AccentGold)
                        Text(ai.status, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = IosTheme.colors.label)
                        if (ai.activity.isNotBlank()) Text(ai.activity, fontSize = 11.sp, color = IosTheme.colors.systemPurple)
                        Text(
                            text = when (ai.mode) {
                                DjAiMode.AUTONOMOUS -> if (ai.mixtapeMode) {
                                    "Mixtape Auto-Mix: hook-first ${ai.mixtapeSegmentSeconds}s • auto BPM/key match • rising energy arc"
                                } else "Auto-mixing in real time on the live decks"
                                DjAiMode.ASSISTANT -> "Suggestions ready — you decide when to mix"
                                DjAiMode.OFF -> "Manual mode — AI standing by"
                            },
                            fontSize = 10.sp,
                            color = IosTheme.colors.secondaryLabel,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(ContinuousRoundedRectangle(12.dp))
                            .background(if (ai.running) AppleTokens.AccentRed else AppleTokens.AccentGold)
                            .clickable {
                                if (ai.running) controller.aiEngine.stop("Stopped by user")
                                else {
                                    controller.refreshProDjStatus()
                                    controller.preAnalyzeUpcoming()
                                    controller.aiEngine.startAutoDj()
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(if (ai.running) "STOP" else "START AI DJ", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (ai.running) Color.White else AppleTokens.Ink)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SnapPill("AUTONOMOUS", ai.mode == DjAiMode.AUTONOMOUS, IosTheme.colors.systemGreen, Modifier.weight(1f)) { controller.aiEngine.setMode(DjAiMode.AUTONOMOUS) }
                    SnapPill("ASSISTANT", ai.mode == DjAiMode.ASSISTANT, IosTheme.colors.systemCyan, Modifier.weight(1f)) { controller.aiEngine.setMode(DjAiMode.ASSISTANT) }
                    SnapPill("MANUAL", ai.mode == DjAiMode.OFF, IosTheme.colors.systemOrange, Modifier.weight(1f)) { controller.aiEngine.setMode(DjAiMode.OFF) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DjPersonality.entries.forEach { p ->
                        SnapPill(p.label, ai.personality == p, IosTheme.colors.systemPurple) { controller.aiEngine.setPersonality(p) }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SnapPill("MIXTAPE AUTO-MIX", ai.mixtapeMode, IosTheme.colors.systemGreen, Modifier.weight(1.4f)) { controller.aiEngine.setMixtapeMode(!ai.mixtapeMode) }
                    SnapPill("SEG ${ai.mixtapeSegmentSeconds}s", ai.mixtapeMode, IosTheme.colors.systemCyan, Modifier.weight(0.8f)) {
                        val steps = listOf(65, 85, 105, 135)
                        val next = steps[(steps.indexOf(ai.mixtapeSegmentSeconds) + 1) % steps.size]
                        controller.aiEngine.setMixtapeSegmentSeconds(next)
                    }
                    SnapPill("PREP NEXT", false, AppleTokens.AccentGold, Modifier.weight(0.9f)) { controller.aiEngine.prepareNext() }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SnapPill(if (ai.autoDrums) "AI DRUMS ON" else "AI DRUMS OFF", ai.autoDrums, IosTheme.colors.systemYellow, Modifier.weight(1f)) { controller.aiEngine.setAutoDrums(!ai.autoDrums) }
                    SnapPill(if (ai.autoEffects) "AI FX ON" else "AI FX OFF", ai.autoEffects, IosTheme.colors.systemPink, Modifier.weight(1f)) { controller.aiEngine.setAutoEffects(!ai.autoEffects) }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SnapPill("AFRO MIX", ai.personality == DjPersonality.AFROBEATS && ai.running, AppleTokens.AccentGold, Modifier.weight(1f)) {
                        controller.refreshProDjStatus(); controller.preAnalyzeUpcoming(); controller.aiEngine.startAutoDj(DjPersonality.AFROBEATS)
                    }
                    SnapPill("AMAPIANO MIX", ai.personality == DjPersonality.AMAPIANO && ai.running, IosTheme.colors.systemPurple, Modifier.weight(1f)) {
                        controller.refreshProDjStatus(); controller.preAnalyzeUpcoming(); controller.aiEngine.startAutoDj(DjPersonality.AMAPIANO)
                    }
                }
                Text(state.proDjEngineStatus, fontSize = 10.sp, color = if (state.proDjEngineActive) IosTheme.colors.systemGreen else IosTheme.colors.secondaryLabel)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SnapPill(if (ai.autoLeveling) "AUTO LEVEL ON" else "AUTO LEVEL OFF", ai.autoLeveling, IosTheme.colors.systemGreen, Modifier.weight(1f)) { controller.aiEngine.setAutoLeveling(!ai.autoLeveling) }
                    SnapPill(if (ai.harmonicMatching) "HARMONIC ON" else "HARMONIC OFF", ai.harmonicMatching, IosTheme.colors.systemPurple, Modifier.weight(1f)) { controller.aiEngine.setHarmonicMatching(!ai.harmonicMatching) }
                    SnapPill(if (ai.preCuePreview) "PRE-CUE ON" else "PRE-CUE OFF", ai.preCuePreview, IosTheme.colors.systemCyan, Modifier.weight(1f)) { controller.aiEngine.setPreCuePreview(!ai.preCuePreview) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("TRANSITION", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = IosTheme.colors.secondaryLabel)
                    TransitionStylePref.entries.forEach { style ->
                        SnapPill(style.label, ai.transitionStyle == style, IosTheme.colors.systemOrange) { controller.aiEngine.setTransitionStyle(style) }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(6, 10, 14, 18).forEach { sec ->
                        SnapPill("${sec}s", ai.transitionLengthSec == sec, IosTheme.colors.systemBlue, Modifier.weight(1f)) { controller.aiEngine.setTransitionLengthSec(sec) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ENERGY CURVE", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = IosTheme.colors.secondaryLabel)
                    EnergyCurvePreset.entries.forEach { preset ->
                        SnapPill(preset.label, ai.energyPreset == preset, AppleTokens.AccentGold) { controller.aiEngine.setEnergyPreset(preset) }
                    }
                }
                if (ai.compatibleNext.isNotEmpty()) {
                    Text("Compatible next: ${ai.compatibleNext.take(3).joinToString(" • ")}", fontSize = 10.sp, color = IosTheme.colors.secondaryLabel, maxLines = 2)
                }
                DspSliderRow(
                    label = "AI MIX INTENSITY",
                    valueText = "${(ai.mixingIntensity * 100).roundToInt()}%",
                    value = ai.mixingIntensity,
                    range = 0f..1f,
                    onReset = { controller.aiEngine.setMixingIntensity(0.6f) },
                    onValueChange = { controller.aiEngine.setMixingIntensity(it) },
                )
                DspSliderRow(
                    label = "AI ENERGY TARGET",
                    valueText = "${(ai.energyTarget * 100).roundToInt()}%",
                    value = ai.energyTarget,
                    range = 0f..1f,
                    onReset = { controller.aiEngine.setEnergyTarget(0.7f) },
                    onValueChange = { controller.aiEngine.setEnergyTarget(it) },
                )
                DspSliderRow(
                    label = "AI FX INTENSITY",
                    valueText = "${(ai.effectsIntensity * 100).roundToInt()}%",
                    value = ai.effectsIntensity,
                    range = 0f..1f,
                    onReset = { controller.aiEngine.setEffectsIntensity(0.5f) },
                    onValueChange = { controller.aiEngine.setEffectsIntensity(it) },
                )
                if (ai.mode == DjAiMode.ASSISTANT && ai.preview.isNotBlank()) {
                    Text(
                        ai.preview,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = IosTheme.colors.systemGreen,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SnapPill("SYNC", false, IosTheme.colors.systemCyan, Modifier.weight(1f)) { controller.aiEngine.syncStandby() }
                    SnapPill("MIX NOW", false, AppleTokens.AccentRed, Modifier.weight(1f)) { controller.aiEngine.triggerTransitionNow() }
                    SnapPill("APPLY", true, IosTheme.colors.systemGreen, Modifier.weight(1f)) { controller.aiEngine.applySuggestion() }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val armed = ai.armedAction.isNotBlank()
                    SnapPill(if (armed) "ARMED" else "ARM MIX", armed, IosTheme.colors.systemYellow, Modifier.weight(1f)) {
                        if (armed) controller.aiEngine.cancelArmedMix() else controller.aiEngine.armMixWindow()
                    }
                    SnapPill("STANDBY", ai.mode == DjAiMode.ASSISTANT, IosTheme.colors.systemOrange, Modifier.weight(1f)) { controller.aiEngine.takeManualControl() }
                }
                if (ai.nextTrackTitle != null) {
                    Text("Next: ${ai.nextTrackTitle}${ai.nextTrackArtist?.let { " • $it" } ?: ""}", fontSize = 11.sp, color = IosTheme.colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (ai.suggestions.isNotEmpty()) {
                    Text("Suggestions: " + ai.suggestions.take(2).joinToString("  •  "), fontSize = 10.sp, color = IosTheme.colors.tertiaryLabel, maxLines = 2)
                }
                if (ai.armedAction.isNotBlank()) {
                    Text("Armed: ${ai.armedAction}", fontSize = 10.sp, color = IosTheme.colors.systemYellow, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (ai.lastAction.isNotBlank()) {
                    Text("Last: ${ai.lastAction}", fontSize = 10.sp, color = IosTheme.colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (ai.history.isNotEmpty()) {
                    Text("AI log: ${ai.history.take(3).joinToString(" · ")}", fontSize = 9.sp, color = IosTheme.colors.tertiaryLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val sendCommand = {
                        val cmd = aiCommand.trim()
                        if (cmd.isNotEmpty()) {
                            controller.aiEngine.requestSuggestion(cmd)
                            aiCommand = ""
                        }
                    }
                    OutlinedTextField(
                        value = aiCommand,
                        onValueChange = { aiCommand = it },
                        placeholder = { Text("Try: afro mix, mix now, sort queue, help…") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendCommand() }),
                        modifier = Modifier.weight(1f),
                    )
                    SnapPill("SEND", false, IosTheme.colors.systemPurple) { sendCommand() }
                }
            }

            // Real-Time Beat Phase Alignment Bar (Deck A vs Deck B)
            GlassSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("A", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = IosTheme.colors.systemCyan)
                        repeat(4) { b ->
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (state.deckA.isPlaying && state.deckA.beatIndex == b) IosTheme.colors.systemCyan
                                        else IosTheme.colors.tertiarySystemFill
                                    )
                            )
                        }
                    }

                    val driftAbs = abs(state.phaseDriftMs)
                    val locked = state.deckA.bpm > 20f && state.deckB.bpm > 20f && driftAbs <= 22
                    Text(
                        text = when {
                            locked -> "PHASE LOCKED"
                            state.deckA.bpm > 20f && state.deckB.bpm > 20f -> "DRIFT ${state.phaseDriftMs}ms"
                            else -> "BEAT PHASE"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (locked) IosTheme.colors.systemGreen else IosTheme.colors.secondaryLabel,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        repeat(4) { b ->
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (state.deckB.isPlaying && state.deckB.beatIndex == b) IosTheme.colors.systemOrange
                                        else IosTheme.colors.tertiarySystemFill
                                    )
                            )
                        }
                        Text("B", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = IosTheme.colors.systemOrange)
                    }
                }
            }

            // Master Action Strip: Mix Recorder + Hook Trim + Quantize + AI Set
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
                    label = if (state.hookTrimEnabled && remixConsoleEnabled) "HOOK ON" else "HOOK OFF",
                    active = state.hookTrimEnabled && remixConsoleEnabled,
                    tint = IosTheme.colors.systemOrange,
                ) {
                    val nextHook = !(hookTrimPref && state.hookTrimEnabled)
                    onHookTrimPrefChange(nextHook)
                    controller.setHookTrim(nextHook)
                }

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

            // Split Cue + Auto-Sort + Queue Deck Loader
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
                    label = "AUTO-SORT",
                    active = false,
                    tint = IosTheme.colors.systemPurple,
                    modifier = Modifier.weight(1f),
                ) { controller.sortQueueHarmonically() }

                SnapPill(
                    label = "QUEUE (${state.queueTracks.size})",
                    active = showQueueLoader,
                    tint = IosTheme.colors.systemOrange,
                    modifier = Modifier.weight(1f),
                ) { showQueueLoader = !showQueueLoader }
            }

            if (showQueueLoader && state.queueTracks.isNotEmpty()) {
                GlassSectionCard {
                    Text(
                        text = "LOAD FROM QUEUE",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = IosTheme.colors.secondaryLabel,
                    )
                    state.queueTracks.take(10).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = row.title,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = IosTheme.colors.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val metaText = buildString {
                                    append(row.artist)
                                    if (row.bpm > 0f) append(" • ${row.bpm.roundToInt()} BPM")
                                    row.camelotKey?.let { append(" • $it") }
                                }
                                Text(
                                    text = metaText,
                                    fontSize = 10.sp,
                                    color = IosTheme.colors.secondaryLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            SnapPill(label = "LOAD A", active = false, tint = IosTheme.colors.systemCyan) {
                                controller.loadQueueIndexToDeck(row.index, DeckId.A)
                            }
                            SnapPill(label = "LOAD B", active = false, tint = IosTheme.colors.systemOrange) {
                                controller.loadQueueIndexToDeck(row.index, DeckId.B)
                            }
                        }
                    }
                }
            }

            if (state.harmonicMatchLabel != null || state.nextDropCountdownSec != null || state.statusBanner != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        (state.statusBanner ?: state.harmonicMatchLabel)?.let {
                            Text(
                                text = it,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = IosTheme.colors.systemPurple,
                                modifier = Modifier.weight(1f),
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
                    val harmonic = state.harmonicMatchLabel
                    val banner = state.statusBanner
                    if (banner != null && harmonic != null && harmonic != banner) {
                        Text(
                            text = harmonic,
                            fontSize = 10.sp,
                            color = IosTheme.colors.secondaryLabel,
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
                onBackspin = { controller.triggerBackspin(DeckId.A) },
                onScratch = { controller.triggerScratch(DeckId.A) },
                onLoadNext = { controller.loadNextFromQueue(DeckId.A) },
                onJumpHook = { controller.jumpToHook(DeckId.A) },
                onSyncBpm = { controller.syncBpm(DeckId.A) },
                onToggleLoop = { beats -> controller.toggleLoop(DeckId.A, beats) },
                onBeatRoll = { beats -> controller.toggleBeatRoll(DeckId.A, beats) },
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
                onBackspin = { controller.triggerBackspin(DeckId.B) },
                onScratch = { controller.triggerScratch(DeckId.B) },
                onLoadNext = { controller.loadNextFromQueue(DeckId.B) },
                onJumpHook = { controller.jumpToHook(DeckId.B) },
                onSyncBpm = { controller.syncBpm(DeckId.B) },
                onToggleLoop = { beats -> controller.toggleLoop(DeckId.B, beats) },
                onBeatRoll = { beats -> controller.toggleBeatRoll(DeckId.B, beats) },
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
                        active = abs(state.crossfader) < 0.15f,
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

            // Channel Strip: Stems / Vocal Suppression + 3-Band Kill EQ + Filter + Tempo + Key Lock + Live FX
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
                        label = if (selectedDeckState.vocalSuppression > 0.5f) "INST ON" else "INST MODE",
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

                // 3-Band EQ Kill Switches
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SnapPill(
                        label = "KILL LOW",
                        active = selectedDeckState.eqKillLow,
                        tint = AppleTokens.AccentRed,
                        modifier = Modifier.weight(1f),
                    ) { controller.toggleEqKill(mixerDeck, 0) }
                    SnapPill(
                        label = "KILL MID",
                        active = selectedDeckState.eqKillMid,
                        tint = AppleTokens.AccentRed,
                        modifier = Modifier.weight(1f),
                    ) { controller.toggleEqKill(mixerDeck, 1) }
                    SnapPill(
                        label = "KILL HIGH",
                        active = selectedDeckState.eqKillHigh,
                        tint = AppleTokens.AccentRed,
                        modifier = Modifier.weight(1f),
                    ) { controller.toggleEqKill(mixerDeck, 2) }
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
                    valueText = if (selectedDeckState.eqKillLow) "KILLED" else "${signedDb(selectedDeckState.eqLowDb)} dB",
                    value = selectedDeckState.eqLowDb,
                    range = -12f..6f,
                    onReset = { controller.setEq(mixerDeck, 0f, selectedDeckState.eqMidDb, selectedDeckState.eqHighDb) },
                    onValueChange = { controller.setEq(mixerDeck, it, selectedDeckState.eqMidDb, selectedDeckState.eqHighDb) },
                )
                DspSliderRow(
                    label = "MID EQ (1kHz)",
                    valueText = if (selectedDeckState.eqKillMid) "KILLED" else "${signedDb(selectedDeckState.eqMidDb)} dB",
                    value = selectedDeckState.eqMidDb,
                    range = -12f..6f,
                    onReset = { controller.setEq(mixerDeck, selectedDeckState.eqLowDb, 0f, selectedDeckState.eqHighDb) },
                    onValueChange = { controller.setEq(mixerDeck, selectedDeckState.eqLowDb, it, selectedDeckState.eqHighDb) },
                )
                DspSliderRow(
                    label = "HIGH EQ (8.5kHz)",
                    valueText = if (selectedDeckState.eqKillHigh) "KILLED" else "${signedDb(selectedDeckState.eqHighDb)} dB",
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

                // Beat-Synced Delay Time Division
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "FX BEAT",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = IosTheme.colors.secondaryLabel,
                    )
                    listOf(0.25f to "1/4", 0.5f to "1/2", 0.75f to "3/4", 1.0f to "1B").forEach { (div, lbl) ->
                        SnapPill(
                            label = lbl,
                            active = abs(selectedDeckState.delayBeatDiv - div) < 0.02f,
                            tint = IosTheme.colors.systemCyan,
                            modifier = Modifier.weight(1f),
                        ) { controller.setDelayBeatDivision(mixerDeck, div) }
                    }
                }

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
                        DjEffectType.REVERB to "REVERB",
                        DjEffectType.DELAY to "DELAY",
                        DjEffectType.ECHO_FREEZE to "FREEZE",
                        DjEffectType.FLANGER to "FLANGER",
                        DjEffectType.BITCRUSH to "BITCRUSH",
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

            // Recording gain meter
            GlassSectionCard {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("MIX RECORD LEVEL", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = IosTheme.colors.secondaryLabel)
                    Text(if (state.isRecording) "${state.recordingLevelDb.toInt()} dB" else "idle", fontSize = 12.sp, color = if (state.recordingLevelDb > -6f) AppleTokens.AccentRed else IosTheme.colors.systemGreen)
                }
                val level = ((state.recordingLevelDb + 60f) / 60f).coerceIn(0f, 1f)
                Box(modifier = Modifier.fillMaxWidth().height(10.dp).clip(ContinuousRoundedRectangle(6.dp)).background(Color.White.copy(alpha = 0.10f))) {
                    Box(modifier = Modifier.fillMaxWidth(level).height(10.dp).background(if (state.recordingLevelDb > -6f) AppleTokens.AccentRed else IosTheme.colors.systemGreen))
                }
                Text("Auto-limiter active on recording to prevent clipping.", fontSize = 10.sp, color = IosTheme.colors.secondaryLabel)
            }

            // Saved Mix History (Play, Export M4A, Share, Delete)
            if (state.recordedMixes.isNotEmpty()) {
                GlassSectionCard {
                    Text(
                        text = "RECORDED MIXES (${state.recordedMixes.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = IosTheme.colors.secondaryLabel,
                    )
                    state.recordedMixes.take(8).forEach { mix ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                                    text = "${mix.sizeKb} KB",
                                    fontSize = 10.sp,
                                    color = IosTheme.colors.secondaryLabel,
                                )
                            }
                            SnapPill(label = "PLAY", active = false, tint = IosTheme.colors.systemGreen) {
                                controller.playSavedMix(mix.path)
                            }
                            if (mix.name.endsWith(".wav", ignoreCase = true)) {
                                SnapPill(label = "M4A", active = false, tint = IosTheme.colors.systemCyan) {
                                    controller.exportSavedMixToM4a(mix.path)
                                }
                            }
                            SnapPill(label = "TXT", active = false, tint = IosTheme.colors.systemOrange) {
                                controller.exportMixTracklist(mix.path)
                            }
                            SnapPill(label = "SHARE", active = false, tint = IosTheme.colors.systemPurple) {
                                controller.shareSavedMix(mix.path)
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
    onBackspin: () -> Unit,
    onScratch: () -> Unit,
    onLoadNext: () -> Unit,
    onJumpHook: () -> Unit,
    onSyncBpm: () -> Unit,
    onToggleLoop: (Float) -> Unit,
    onBeatRoll: (Float) -> Unit,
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
            // Interactive Vinyl Jog Wheel Platter (drag to pitch nudge, long-press to backspin)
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
                            onNudge((dragAmount / 80f).coerceIn(-0.08f, 0.08f))
                        }
                    }
                    .combinedClickable(
                        onClick = { onSelectMixer() },
                        onLongClick = { onBackspin() },
                    )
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

        // Beat Jump + HOOK + SYNC + NEXT
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SnapPill(label = "-4B", active = false, tint = accentColor) { onBeatJump(-4f) }
            SnapPill(label = "+4B", active = false, tint = accentColor) { onBeatJump(4f) }
            SnapPill(label = "HOOK", active = false, tint = IosTheme.colors.systemOrange) { onJumpHook() }
            SnapPill(label = "SYNC", active = abs(deck.tempoRatio - 1f) > 0.005f, tint = accentColor, modifier = Modifier.weight(1f)) {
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
                val active = deck.loopActive && abs(deck.loopBeats - beats) < 0.05f
                SnapPill(
                    label = label,
                    active = active,
                    tint = IosTheme.colors.systemGreen,
                    modifier = Modifier.weight(1f),
                ) { onToggleLoop(beats) }
            }
            SnapPill(label = "EXIT", active = false, tint = AppleTokens.AccentRed) { onExitLoop() }
        }

        // Beat Roll / Stutter Micro-Slice Pads
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "ROLL",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = IosTheme.colors.secondaryLabel,
                modifier = Modifier.width(38.dp),
            )
            listOf(0.125f to "1/8", 0.25f to "1/4", 0.5f to "1/2", 1f to "1B").forEach { (beats, label) ->
                val active = deck.loopActive && abs(deck.loopBeats - beats) < 0.02f
                SnapPill(
                    label = label,
                    active = active,
                    tint = IosTheme.colors.systemPurple,
                    modifier = Modifier.weight(1f),
                ) { onBeatRoll(beats) }
            }
            SnapPill(label = "SPIN", active = false, tint = IosTheme.colors.systemOrange) { onBackspin() }
            SnapPill(label = "SCRATCH", active = false, tint = IosTheme.colors.systemTeal) { onScratch() }
        }

        // 8 Persistent Hot Cue Pads (2 rows of 4)
        val cueColors = listOf(
            IosTheme.colors.systemRed,
            IosTheme.colors.systemYellow,
            IosTheme.colors.systemGreen,
            IosTheme.colors.systemPurple,
            IosTheme.colors.systemCyan,
            IosTheme.colors.systemOrange,
            IosTheme.colors.systemTeal,
            IosTheme.colors.systemPink,
        )
        listOf(0..3, 4..7).forEach { range ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (slot in range) {
                    val cue = deck.hotCues.getOrNull(slot)
                    val padColor = cueColors[slot % cueColors.size]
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
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = cue?.label ?: "CUE ${slot + 1}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (cue != null) padColor else IosTheme.colors.secondaryLabel,
                            )
                            Text(
                                text = if (cue != null) formatClock(cue.positionMs) else "Set",
                                fontSize = 9.sp,
                                color = IosTheme.colors.tertiaryLabel,
                            )
                        }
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
        IosTheme.colors.systemCyan,
        IosTheme.colors.systemOrange,
        IosTheme.colors.systemTeal,
        IosTheme.colors.systemPink,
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

            if (bpm > 20f && durationMs > 0L) {
                val barMs = ((60_000f / bpm) * 4f).coerceAtLeast(50f)
                var t = anchorBeatMs
                var drawn = 0
                while (t < durationMs.toFloat() && drawn < 512) {
                    drawn++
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
