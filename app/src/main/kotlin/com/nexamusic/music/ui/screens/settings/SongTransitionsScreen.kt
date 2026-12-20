/**
 * NexaMusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.nexamusic.music.ui.screens.settings

import com.nexamusic.music.ui.component.sf
import com.nexamusic.music.ui.component.SymbolIcon
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.nexamusic.music.R
import com.nexamusic.music.constants.AutoDjMixingEnabledKey
import com.nexamusic.music.constants.HookFirstTrimEnabledKey
import com.nexamusic.music.constants.RemixConsoleEnabledKey
import com.nexamusic.music.constants.HookWindowSecondsKey
import com.nexamusic.music.constants.CreativeTransitionsEnabledKey
import com.nexamusic.music.constants.CrossfadeDurationKey
import com.nexamusic.music.constants.CrossfadeEnabledKey
import com.nexamusic.music.constants.BitPerfectKey
import com.nexamusic.music.constants.DjReverbTypeKey
import com.nexamusic.music.constants.DjDelayTypeKey
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexamusic.music.playback.dj.LibraryAnalysis
import com.nexamusic.music.playback.smart.DemucsInstall
import com.nexamusic.music.playback.smart.DemucsModel
import com.nexamusic.music.playback.smart.StemQuality
import com.nexamusic.music.playback.smart.StemStore
import com.nexamusic.music.constants.DemucsModelUrlKey
import com.nexamusic.music.constants.StemQualityKey
import com.nexamusic.music.ui.component.TextFieldDialog
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.nexamusic.music.playback.audio.ReverbType
import com.nexamusic.music.playback.audio.DelayType
import com.nexamusic.music.ui.component.EnumDialog
import com.nexamusic.music.ui.component.IosSettingsGroup
import com.nexamusic.music.ui.component.IosSettingsItem
import com.nexamusic.music.ui.ios.compat.AppTheme
import com.nexamusic.music.ui.ios.compat.Icon
import com.nexamusic.music.ui.ios.compat.Slider
import com.nexamusic.music.ui.ios.compat.Switch
import com.nexamusic.music.ui.ios.compat.Text
import com.nexamusic.music.utils.rememberPreference
import com.nexamusic.music.utils.rememberEnumPreference

/** Apple's slider runs 1s to 12s; older installs may have stored up to 15s, so clamp on read. */
private const val MinFadeSeconds = 1f
private const val MaxFadeSeconds = 12f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongTransitionsScreen(navController: NavController) {
    val (enabled, onEnabledChange) = rememberPreference(CrossfadeEnabledKey, defaultValue = true)
    val (autoMix, onAutoMixChange) = rememberPreference(AutoDjMixingEnabledKey, defaultValue = true)
    val (duration, onDurationChange) = rememberPreference(CrossfadeDurationKey, defaultValue = 5f)
    val (creative, onCreativeChange) = rememberPreference(CreativeTransitionsEnabledKey, defaultValue = true)
    val (hookTrim, onHookTrimChange) = rememberPreference(HookFirstTrimEnabledKey, defaultValue = false)
    val (remixConsoleEnabled, onRemixConsoleEnabledChange) = rememberPreference(RemixConsoleEnabledKey, defaultValue = true)
    val (hookWindowSec, onHookWindowSecChange) = rememberPreference(HookWindowSecondsKey, defaultValue = 65)
    val (bitPerfect) = rememberPreference(BitPerfectKey, false)
    val (reverb, onReverbChange) = rememberEnumPreference(DjReverbTypeKey, ReverbType.AUTO)
    val (delay, onDelayChange) = rememberEnumPreference(DjDelayTypeKey, DelayType.AUTO)
    var showReverbDialog by rememberSaveable { mutableStateOf(false) }
    var showDelayDialog by rememberSaveable { mutableStateOf(false) }
    val transitionsAvailable = remixConsoleEnabled && enabled && !bitPerfect
    val context = androidx.compose.ui.platform.LocalContext.current
    val database = com.nexamusic.music.LocalDatabase.current.get()
    val analysis by LibraryAnalysis.progress.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var stemBytes by remember { mutableStateOf(StemStore.totalBytes(context)) }
    val (stemQuality, onStemQualityChange) = rememberEnumPreference(StemQualityKey, StemQuality.FAST)
    val (modelUrl, onModelUrlChange) = rememberPreference(DemucsModelUrlKey, "")
    var showStemQualityDialog by rememberSaveable { mutableStateOf(false) }
    var showLibraryStemNotice by rememberSaveable { mutableStateOf(false) }
    var libraryStemBytes by remember { mutableStateOf(0L) }
    var showModelDialog by rememberSaveable { mutableStateOf(false) }
    var modelInstalled by remember { mutableStateOf(DemucsModel.isInstalled(context)) }
    var modelProgress by remember { mutableStateOf<Float?>(null) }

    if (showLibraryStemNotice) {
        com.nexamusic.music.ui.component.StemNoticeDialog(
            bytes = libraryStemBytes,
            onDismiss = { showLibraryStemNotice = false },
            onConfirm = {
                showLibraryStemNotice = false
                scope.launch(Dispatchers.IO) { LibraryAnalysis.analyzeLibrary(context, database, stems = true) }
            },
        )
    }
    if (showStemQualityDialog) {
        EnumDialog(
            title = stringResource(R.string.stem_quality),
            current = stemQuality,
            values = StemQuality.entries,
            valueText = {
                stringResource(if (it == StemQuality.FAST) R.string.stem_quality_fast else R.string.stem_quality_demucs)
            },
            onSelect = {
                onStemQualityChange(it)
                showStemQualityDialog = false
            },
            onDismiss = { showStemQualityDialog = false },
        )
    }
    if (showModelDialog) {
        TextFieldDialog(
            title = { Text(stringResource(R.string.demucs_model)) },
            initialTextFieldValue = TextFieldValue(modelUrl),
            placeholder = { Text("https://…/htdemucs.onnx") },
            extraContent = { Text(stringResource(R.string.demucs_notice), modifier = Modifier.padding(top = 8.dp)) },
            onDone = { url ->
                onModelUrlChange(url.trim())
                scope.launch {
                    modelProgress = 0f
                    val result = DemucsModel.install(context, url.trim()) { modelProgress = it }
                    modelProgress = null
                    modelInstalled = DemucsModel.isInstalled(context)
                    val message = when (result) {
                        DemucsInstall.OK -> R.string.demucs_ready
                        DemucsInstall.DOWNLOAD_FAILED -> R.string.demucs_download_failed
                        DemucsInstall.INCOMPATIBLE -> R.string.demucs_incompatible
                    }
                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
                }
            },
            onDismiss = { showModelDialog = false },
        )
    }
    if (showReverbDialog) {
        EnumDialog(
            title = stringResource(R.string.dj_reverb_type),
            current = reverb,
            values = ReverbType.entries,
            valueText = { it.displayName() },
            onSelect = {
                onReverbChange(it)
                showReverbDialog = false
            },
            onDismiss = { showReverbDialog = false },
        )
    }
    if (showDelayDialog) {
        EnumDialog(
            title = stringResource(R.string.dj_delay_type),
            current = delay,
            values = DelayType.entries,
            valueText = { it.displayName() },
            onSelect = {
                onDelayChange(it)
                showDelayDialog = false
            },
            onDismiss = { showDelayDialog = false },
        )
    }

    SettingsLazyPage(
        navController = navController,
        title = stringResource(R.string.song_transitions),
        horizontalPadding = 16.dp,
    ) {
        item(key = "song_transitions_content") {
            Column {
                IosSettingsGroup(
                    items = listOf(
                        IosSettingsItem(
                            icon = painterResource(R.drawable.equalizer),
                            title = { Text("DJ Remix Mode") },
                            description = {
                                Text(
                                    if (remixConsoleEnabled) {
                                        "ON: Hook-first remix playback & auto beat-mixing active"
                                    } else {
                                        "OFF: Normal full-song playback (Home & Player options stay visible)"
                                    }
                                )
                            },
                            trailingContent = { Switch(checked = remixConsoleEnabled, onCheckedChange = onRemixConsoleEnabledChange) },
                            onClick = { onRemixConsoleEnabledChange(!remixConsoleEnabled) },
                        ),
                        IosSettingsItem(
                            icon = painterResource(R.drawable.ic_queue_crossfade),
                            title = { Text(stringResource(R.string.song_transitions)) },
                            enabled = remixConsoleEnabled && !bitPerfect,
                            trailingContent = { Switch(checked = remixConsoleEnabled && enabled, onCheckedChange = onEnabledChange) },
                            onClick = if (remixConsoleEnabled && !bitPerfect) {
                                { onEnabledChange(!enabled) }
                            } else null,
                        ),
                    ),
                )
                Footnote(stringResource(R.string.song_transitions_desc))
                if (bitPerfect) Footnote(stringResource(R.string.dj_bit_perfect_note))

                Spacer(Modifier.height(8.dp))
                IosSettingsGroup(
                    title = stringResource(R.string.transition_style),
                    items = listOf(
                        IosSettingsItem(
                            icon = painterResource(R.drawable.equalizer),
                            title = { Text(stringResource(R.string.transition_automix)) },
                            description = { Text(stringResource(R.string.transition_automix_desc)) },
                            enabled = transitionsAvailable,
                            trailingContent = { if (transitionsAvailable && autoMix) CheckMark() else Spacer(Modifier.size(24.dp)) },
                            onClick = if (transitionsAvailable) {
                                { onAutoMixChange(true) }
                            } else null,
                        ),
                        IosSettingsItem(
                            icon = painterResource(R.drawable.ic_queue_crossfade),
                            title = { Text(stringResource(R.string.crossfade)) },
                            description = { Text(stringResource(R.string.transition_crossfade_desc)) },
                            enabled = transitionsAvailable,
                            trailingContent = { if (transitionsAvailable && !autoMix) CheckMark() else Spacer(Modifier.size(24.dp)) },
                            onClick = if (transitionsAvailable) {
                                { onAutoMixChange(false) }
                            } else null,
                        ),
                    ),
                )

                if (transitionsAvailable && autoMix) {
                    Spacer(Modifier.height(16.dp))
                    IosSettingsGroup(
                        items = listOf(
                            IosSettingsItem(
                                icon = painterResource(R.drawable.equalizer),
                                title = { Text(stringResource(R.string.creative_transitions)) },
                                description = { Text(stringResource(R.string.creative_transitions_desc)) },
                                trailingContent = { Switch(checked = creative, onCheckedChange = onCreativeChange) },
                                onClick = { onCreativeChange(!creative) },
                            ),
                            IosSettingsItem(
                                icon = painterResource(R.drawable.equalizer),
                                title = { Text("Hook-First Main Part Trim") },
                                description = { Text("Jump straight into each song's main hook and DJ-mix to the next drop") },
                                trailingContent = { Switch(checked = hookTrim, onCheckedChange = onHookTrimChange) },
                                onClick = { onHookTrimChange(!hookTrim) },
                            ),
                            IosSettingsItem(
                                icon = painterResource(R.drawable.equalizer),
                                title = { Text("Hook Window Duration") },
                                description = {
                                    Text(
                                        when (hookWindowSec) {
                                            45 -> "45 seconds (Fast Party)"
                                            65 -> "65 seconds (Default)"
                                            85 -> "85 seconds (Extended)"
                                            105 -> "105 seconds (Long Club Mix)"
                                            0 -> "Full Song"
                                            else -> "${hookWindowSec} seconds"
                                        }
                                    )
                                },
                                onClick = {
                                    val next = when (hookWindowSec) {
                                        45 -> 65
                                        65 -> 85
                                        85 -> 105
                                        105 -> 0
                                        else -> 45
                                    }
                                    onHookWindowSecChange(next)
                                },
                            ),
                        ),
                    )
                    Spacer(Modifier.height(16.dp))
                    IosSettingsGroup(
                        items = listOf(
                            IosSettingsItem(
                                icon = painterResource(R.drawable.equalizer),
                                title = { Text(stringResource(R.string.analyze_library)) },
                                description = {
                                    Text(
                                        if (analysis.running) {
                                            stringResource(R.string.analyze_library_progress, analysis.done, analysis.total)
                                        } else stringResource(R.string.analyze_library_desc)
                                    )
                                },
                                onClick = {
                                    if (analysis.running) LibraryAnalysis.cancel()
                                    else scope.launch(Dispatchers.IO) { LibraryAnalysis.analyzeLibrary(context, database) }
                                },
                            ),
                            IosSettingsItem(
                                icon = painterResource(R.drawable.equalizer),
                                title = { Text(stringResource(R.string.split_stems_library)) },
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        val stems = if (stemQuality == StemQuality.DEMUCS && modelInstalled) 4 else 2
                                        libraryStemBytes = database.localDurationTotal() * stems * 96_000L / 8L
                                        showLibraryStemNotice = true
                                    }
                                },
                            ),
                            IosSettingsItem(
                                icon = painterResource(R.drawable.equalizer),
                                title = { Text(stringResource(R.string.stem_quality)) },
                                description = {
                                    Text(stringResource(if (stemQuality == StemQuality.FAST) R.string.stem_quality_fast else R.string.stem_quality_demucs))
                                },
                                onClick = { showStemQualityDialog = true },
                            ),
                            IosSettingsItem(
                                icon = painterResource(R.drawable.equalizer),
                                title = { Text(stringResource(R.string.demucs_model)) },
                                description = {
                                    Text(
                                        modelProgress?.let { stringResource(R.string.demucs_downloading, (it * 100).toInt()) }
                                            ?: if (modelInstalled) {
                                                stringResource(R.string.demucs_installed, android.text.format.Formatter.formatShortFileSize(context, DemucsModel.sizeBytes(context)))
                                            } else stringResource(R.string.demucs_missing),
                                    )
                                },
                                onClick = {
                                    if (modelProgress == null) {
                                        if (modelInstalled) {
                                            DemucsModel.delete(context)
                                            modelInstalled = false
                                        } else showModelDialog = true
                                    }
                                },
                            ),
                            IosSettingsItem(
                                icon = painterResource(R.drawable.equalizer),
                                title = { Text(stringResource(R.string.stems_storage)) },
                                description = { Text(android.text.format.Formatter.formatShortFileSize(context, stemBytes)) },
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        StemStore.clear(context)
                                        stemBytes = StemStore.totalBytes(context)
                                    }
                                },
                            ),
                        ),
                    )
                    if (creative) {
                        Spacer(Modifier.height(16.dp))
                        IosSettingsGroup(
                            items = listOf(
                                IosSettingsItem(
                                    icon = painterResource(R.drawable.equalizer),
                                    title = { Text(stringResource(R.string.dj_reverb_type)) },
                                    description = { Text(reverb.displayName()) },
                                    onClick = { showReverbDialog = true },
                                ),
                                IosSettingsItem(
                                    icon = painterResource(R.drawable.equalizer),
                                    title = { Text(stringResource(R.string.dj_delay_type)) },
                                    description = { Text(delay.displayName()) },
                                    onClick = { showDelayDialog = true },
                                ),
                            ),
                        )
                        Footnote(stringResource(R.string.dj_effect_programs_desc))
                    }
                }

                if (transitionsAvailable && !autoMix) {
                    Spacer(Modifier.height(16.dp))
                    val seconds = duration.coerceIn(MinFadeSeconds, MaxFadeSeconds)
                    IosSettingsGroup(
                        title = stringResource(R.string.crossfade_duration),
                        items = listOf(
                            IosSettingsItem(
                                title = {
                                    Text(pluralStringResource(R.plurals.seconds, seconds.toInt(), seconds.toInt()))
                                },
                                description = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("${MinFadeSeconds.toInt()}s", color = AppTheme.colorScheme.onSurfaceVariant)
                                        Slider(
                                            value = seconds,
                                            onValueChange = onDurationChange,
                                            valueRange = MinFadeSeconds..MaxFadeSeconds,
                                            steps = (MaxFadeSeconds - MinFadeSeconds).toInt() - 1,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(horizontal = 8.dp),
                                        )
                                        Text("${MaxFadeSeconds.toInt()}s", color = AppTheme.colorScheme.onSurfaceVariant)
                                    }
                                },
                            ),
                        ),
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ReverbType.displayName(): String = stringResource(
    when (this) {
        ReverbType.AUTO -> R.string.dj_effect_auto
        ReverbType.ROOM -> R.string.dj_reverb_room
        ReverbType.PLATE -> R.string.dj_reverb_plate
        ReverbType.HALL -> R.string.dj_reverb_hall
    },
)

@Composable
private fun DelayType.displayName(): String = stringResource(
    when (this) {
        DelayType.AUTO -> R.string.dj_effect_auto
        DelayType.STEREO -> R.string.dj_delay_stereo
        DelayType.PING_PONG -> R.string.dj_delay_ping_pong
        DelayType.TAPE -> R.string.dj_delay_tape
        DelayType.FILTERED -> R.string.dj_delay_filtered
        DelayType.SLAPBACK -> R.string.dj_delay_slapback
    },
)

@Composable
private fun CheckMark() {
    SymbolIcon(symbol = sf("checkmark"), contentDescription = null, tint = AppTheme.colorScheme.primary)
}

@Composable
private fun Footnote(text: String) {
    Text(
        text = text,
        color = AppTheme.colorScheme.onSurfaceVariant,
        style = AppTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
