/**
 * NexaMusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.nexamusic.music.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.nexamusic.music.R
import com.nexamusic.music.constants.AppleMusicLyricsBlurKey
import com.nexamusic.music.constants.FullscreenLyricsCollapseTopKey
import com.nexamusic.music.constants.LyricsAnimationStyle
import com.nexamusic.music.constants.LyricsAnimationStyleKey
import com.nexamusic.music.constants.LyricsClickKey
import com.nexamusic.music.constants.LyricsFontKey
import com.nexamusic.music.constants.LyricsGlowEffectKey
import com.nexamusic.music.constants.LyricsProviderOrderKey
import com.nexamusic.music.constants.LyricsRomanizeAsMainKey
import com.nexamusic.music.constants.LyricsRomanizeBelarusianKey
import com.nexamusic.music.constants.LyricsRomanizeBulgarianKey
import com.nexamusic.music.constants.LyricsRomanizeChineseKey
import com.nexamusic.music.constants.LyricsRomanizeHindiKey
import com.nexamusic.music.constants.LyricsRomanizeJapaneseKey
import com.nexamusic.music.constants.LyricsRomanizeKoreanKey
import com.nexamusic.music.constants.LyricsRomanizeKyrgyzKey
import com.nexamusic.music.constants.LyricsRomanizeMacedonianKey
import com.nexamusic.music.constants.LyricsRomanizePunjabiKey
import com.nexamusic.music.constants.LyricsRomanizeRussianKey
import com.nexamusic.music.constants.LyricsRomanizeSerbianKey
import com.nexamusic.music.constants.LyricsRomanizeUkrainianKey
import com.nexamusic.music.constants.LyricsScrollKey
import com.nexamusic.music.constants.LyricsTextPositionKey
import com.nexamusic.music.constants.LyricsTextSizeKey
import com.nexamusic.music.constants.ShowLyricsKey
import com.nexamusic.music.lyrics.LyricsProviderRegistry
import com.nexamusic.music.lyrics.LyricsProviderSettings
import com.nexamusic.music.ui.component.DraggableLyricsProviderItem
import com.nexamusic.music.ui.component.DraggableLyricsProviderList
import com.nexamusic.music.ui.component.IosSettingsGroup
import com.nexamusic.music.ui.component.IosSettingsItem
import com.nexamusic.music.ui.component.lyricsStyleLabel
import com.nexamusic.music.ui.ios.compat.Button
import com.nexamusic.music.ui.ios.compat.OutlinedTextField
import com.nexamusic.music.ui.ios.compat.Switch
import com.nexamusic.music.ui.ios.compat.Text
import com.nexamusic.music.ui.ios.compat.AppTheme
import com.nexamusic.music.utils.dataStore
import com.nexamusic.music.utils.rememberEnumPreference
import com.nexamusic.music.utils.rememberPreference
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSettingsScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentials = remember(context) { context.getSharedPreferences("lyrics_credentials", android.content.Context.MODE_PRIVATE) }
    var paxKey by remember { mutableStateOf(credentials.getString("paxsenix_api_key", "").orEmpty()) }

    val (showLyrics, onShowLyricsChange) = rememberPreference(ShowLyricsKey, defaultValue = true)
    val (lyricsPosition, onLyricsPositionChange) = rememberEnumPreference(LyricsTextPositionKey, defaultValue = LyricsPosition.LEFT)
    val (lyricsClick, onLyricsClickChange) = rememberPreference(LyricsClickKey, defaultValue = true)
    val (lyricsScroll, onLyricsScrollChange) = rememberPreference(LyricsScrollKey, defaultValue = true)

    val (animationStyle, _) = rememberEnumPreference(LyricsAnimationStyleKey, LyricsAnimationStyle.FLAMINGO)
    val (glow, onGlowChange) = rememberPreference(LyricsGlowEffectKey, defaultValue = true)
    val (appleBlur, onAppleBlurChange) = rememberPreference(AppleMusicLyricsBlurKey, defaultValue = true)

    val (lyricsProviderOrder, onLyricsProviderOrderChange) = rememberPreference(key = LyricsProviderOrderKey, defaultValue = "")

    // Abike-style rows: text size and full-screen immersion. Both are backed by real preferences.
    val (controlsVisibleInFullscreen, onControlsVisibleInFullscreenChange) = rememberPreference(FullscreenLyricsCollapseTopKey, defaultValue = true)
    val appearancePrefs by context.dataStore.data.collectAsStateWithLifecycle(initialValue = emptyPreferences())
    val lyricsSize = appearancePrefs[LyricsTextSizeKey] ?: 30f
    val lyricsFont = appearancePrefs[LyricsFontKey] ?: "default"
    val sizePercent = ((lyricsSize / 30f) * 100f).roundToInt()
    val fontLabel = when (lyricsFont) {
        "default" -> "Standard"
        "rounded" -> "Rounded"
        "serif" -> "Serif"
        "monospace" -> "Mono"
        else -> "Custom"
    }
    var showFontSettings by rememberSaveable { mutableStateOf(false) }
    val sourceSummary = LyricsProviderRegistry.deserializeProviderOrder(lyricsProviderOrder)
        .ifEmpty { LyricsProviderRegistry.getDefaultProviderOrder() }
        .map(LyricsProviderRegistry::getDisplayName)
        .joinToString(", then ")

    // Romanization: mirror Abike's single "Romanized lyrics" toggle by applying to all scripts.
    val (romanizeJapanese, onRomanizeJapanese) = rememberPreference(LyricsRomanizeJapaneseKey, true)
    val (romanizeKorean, onRomanizeKorean) = rememberPreference(LyricsRomanizeKoreanKey, true)
    val (romanizeChinese, onRomanizeChinese) = rememberPreference(LyricsRomanizeChineseKey, true)
    val (romanizeRussian, onRomanizeRussian) = rememberPreference(LyricsRomanizeRussianKey, true)
    val (romanizeUkrainian, onRomanizeUkrainian) = rememberPreference(LyricsRomanizeUkrainianKey, true)
    val (romanizeSerbian, onRomanizeSerbian) = rememberPreference(LyricsRomanizeSerbianKey, true)
    val (romanizeBulgarian, onRomanizeBulgarian) = rememberPreference(LyricsRomanizeBulgarianKey, true)
    val (romanizeBelarusian, onRomanizeBelarusian) = rememberPreference(LyricsRomanizeBelarusianKey, true)
    val (romanizeKyrgyz, onRomanizeKyrgyz) = rememberPreference(LyricsRomanizeKyrgyzKey, true)
    val (romanizeMacedonian, onRomanizeMacedonian) = rememberPreference(LyricsRomanizeMacedonianKey, true)
    val (romanizeHindi, onRomanizeHindi) = rememberPreference(LyricsRomanizeHindiKey, true)
    val (romanizePunjabi, onRomanizePunjabi) = rememberPreference(LyricsRomanizePunjabiKey, true)
    val romanizedOn = romanizeJapanese || romanizeKorean || romanizeChinese || romanizeRussian ||
        romanizeUkrainian || romanizeSerbian || romanizeBulgarian || romanizeBelarusian ||
        romanizeKyrgyz || romanizeMacedonian || romanizeHindi || romanizePunjabi
    fun setAllRomanization(enabled: Boolean) {
        onRomanizeJapanese(enabled); onRomanizeKorean(enabled); onRomanizeChinese(enabled)
        onRomanizeRussian(enabled); onRomanizeUkrainian(enabled); onRomanizeSerbian(enabled)
        onRomanizeBulgarian(enabled); onRomanizeBelarusian(enabled); onRomanizeKyrgyz(enabled)
        onRomanizeMacedonian(enabled); onRomanizeHindi(enabled); onRomanizePunjabi(enabled)
    }

    var showProviderPriorityDialog by rememberSaveable { mutableStateOf(false) }
    if (showProviderPriorityDialog) {
        val defaultOrder = LyricsProviderRegistry.getDefaultProviderOrder()
        val providerPreferences by context.dataStore.data.collectAsStateWithLifecycle(initialValue = emptyPreferences())
        val enabledStates = defaultOrder.associateWith {
            providerPreferences[LyricsProviderSettings.enabledKey(it)] ?: LyricsProviderSettings.defaultEnabled(it)
        }
        val savedOrder = LyricsProviderRegistry.deserializeProviderOrder(lyricsProviderOrder)
        val normalizedOrder = savedOrder + defaultOrder.filter { it !in savedOrder }
        val lyricsIcon = painterResource(R.drawable.lyrics)
        val draggableItems = remember { mutableStateListOf<DraggableLyricsProviderItem>() }
        LaunchedEffect(normalizedOrder, enabledStates) {
            draggableItems.clear()
            draggableItems.addAll(
                normalizedOrder.map { name ->
                    DraggableLyricsProviderItem(
                        id = name,
                        name = LyricsProviderRegistry.getDisplayName(name),
                        icon = lyricsIcon,
                        enabled = enabledStates[name] ?: LyricsProviderSettings.defaultEnabled(name),
                    )
                }
            )
        }
        val cardShape = AbsoluteSmoothCornerShape(30.dp, 60)
        val blockShape = AbsoluteSmoothCornerShape(22.dp, 60)
        val actionShape = AbsoluteSmoothCornerShape(18.dp, 60)
        BasicAlertDialog(onDismissRequest = { showProviderPriorityDialog = false }) {
            Surface(
                modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 360.dp),
                shape = cardShape,
                color = AppTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 8.dp,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(shape = blockShape, color = AppTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(text = stringResource(R.string.lyrics_provider_priority), style = AppTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = AppTheme.colorScheme.onSecondaryContainer)
                            Text(text = stringResource(R.string.lyrics_provider_priority_desc), style = AppTheme.typography.bodySmall, color = AppTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Surface(shape = blockShape, color = AppTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().height(320.dp)) {
                        DraggableLyricsProviderList(
                            items = draggableItems,
                            onItemsReordered = { reordered ->
                                onLyricsProviderOrderChange(LyricsProviderRegistry.serializeProviderOrder(reordered.map { it.id }))
                            },
                            onToggleEnabled = { id ->
                                scope.launch {
                                    context.dataStore.edit { prefs ->
                                        val key = LyricsProviderSettings.enabledKey(id)
                                        prefs[key] = !(prefs[key] ?: LyricsProviderSettings.defaultEnabled(id))
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(onClick = { showProviderPriorityDialog = false }, shape = actionShape) {
                            Text(text = stringResource(R.string.close))
                        }
                    }
                }
            }
        }
    }

    if (showFontSettings) {
        BasicAlertDialog(onDismissRequest = { showFontSettings = false }) {
            Surface(
                modifier = Modifier.padding(horizontal = 24.dp).widthIn(max = 420.dp),
                shape = AbsoluteSmoothCornerShape(30.dp, 60),
                color = AppTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 8.dp,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Lyrics text size and font", style = AppTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    LyricsFontSettings()
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Button(onClick = { showFontSettings = false }, shape = AbsoluteSmoothCornerShape(18.dp, 60)) {
                            Text(text = stringResource(R.string.close))
                        }
                    }
                }
            }
        }
    }

    SettingsPage(navController = navController, title = stringResource(R.string.lyrics), horizontalPadding = 16.dp) {
        // DISPLAY
        IosSettingsGroup(
            title = "Display",
            items = listOf(
                IosSettingsItem(
                    icon = painterResource(R.drawable.lyrics),
                    title = { Text("Synced lyrics") },
                    description = { Text("Lights up the words as they're sung") },
                    trailingContent = { Switch(checked = showLyrics, onCheckedChange = onShowLyricsChange) },
                    onClick = { onShowLyricsChange(!showLyrics) },
                ),
                IosSettingsItem(
                    icon = painterResource(R.drawable.lyrics),
                    title = { Text("Lyrics text size") },
                    description = { Text("$sizePercent% · $fontLabel") },
                    onClick = { showFontSettings = true },
                ),
                IosSettingsItem(
                    icon = painterResource(R.drawable.lyrics),
                    title = { Text("Lyrics alignment") },
                    description = { Text(if (lyricsPosition == LyricsPosition.LEFT) "Left" else "Centre") },
                    onClick = { onLyricsPositionChange(if (lyricsPosition == LyricsPosition.LEFT) LyricsPosition.CENTER else LyricsPosition.LEFT) },
                ),
                IosSettingsItem(
                    icon = painterResource(R.drawable.lyrics),
                    title = { Text("Tap lyrics to open") },
                    description = { Text("Jump to the full lyrics view by tapping the lyrics.") },
                    trailingContent = { Switch(checked = lyricsClick, onCheckedChange = onLyricsClickChange) },
                    onClick = { onLyricsClickChange(!lyricsClick) },
                ),
                IosSettingsItem(
                    icon = painterResource(R.drawable.lyrics),
                    title = { Text("Auto-scroll lyrics") },
                    description = { Text("Keep the current line in view as the song plays.") },
                    trailingContent = { Switch(checked = lyricsScroll, onCheckedChange = onLyricsScrollChange) },
                    onClick = { onLyricsScrollChange(!lyricsScroll) },
                ),
                IosSettingsItem(
                    icon = painterResource(R.drawable.lyrics),
                    title = { Text("Lyrics take the screen") },
                    description = { Text("In full-screen lyrics, hide the controls so the words fill the screen.") },
                    trailingContent = {
                        Switch(
                            checked = !controlsVisibleInFullscreen,
                            onCheckedChange = { onControlsVisibleInFullscreenChange(!it) },
                        )
                    },
                    onClick = { onControlsVisibleInFullscreenChange(!controlsVisibleInFullscreen) },
                ),
            ),
        )

        // EFFECTS
        IosSettingsGroup(
            title = "Effects",
            items = listOf(
                IosSettingsItem(
                    icon = painterResource(R.drawable.lyrics),
                    title = { Text("Lyrics animation") },
                    description = { Text("The current line grows and the rest soften") },
                    trailingContent = { Text(lyricsStyleLabel(animationStyle)) },
                    onClick = { SettingsSheets.open = SettingsAction.LyricsStyle },
                ),
                IosSettingsItem(
                    icon = painterResource(R.drawable.lyrics),
                    title = { Text(stringResource(R.string.lyrics_glow_effect)) },
                    description = { Text(stringResource(R.string.lyrics_glow_effect_desc)) },
                    trailingContent = { Switch(checked = glow, onCheckedChange = onGlowChange) },
                    onClick = { onGlowChange(!glow) },
                ),
                IosSettingsItem(
                    icon = painterResource(R.drawable.lyrics),
                    title = { Text("Blur unfocused lyrics") },
                    description = { Text("Keeps the spotlight on the current line.") },
                    trailingContent = { Switch(checked = appleBlur, onCheckedChange = onAppleBlurChange) },
                    onClick = { onAppleBlurChange(!appleBlur) },
                ),
            ),
        )

        Spacer(Modifier.height(20.dp))

        // SOURCES
        IosSettingsGroup(
            title = "Sources",
            items = listOf(
                IosSettingsItem(
                    icon = painterResource(R.drawable.lyrics),
                    title = { Text("Lyrics sources") },
                    description = { Text(sourceSummary) },
                    onClick = { showProviderPriorityDialog = true },
                ),
                IosSettingsItem(
                    icon = painterResource(R.drawable.language),
                    title = { Text("Romanized lyrics") },
                    description = { Text("Show a line in Latin letters under lyrics in other scripts.") },
                    trailingContent = { Switch(checked = romanizedOn, onCheckedChange = { setAllRomanization(it) }) },
                    onClick = { setAllRomanization(!romanizedOn) },
                ),
            ),
        )

        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = paxKey,
            onValueChange = {
                paxKey = it
                credentials.edit().putString("paxsenix_api_key", it.trim()).apply()
            },
            label = { Text("PaxSenix API key") },
            supportingText = { Text("Optional: used by Paxsenix Spotify/Musixmatch sources.") },
            singleLine = true,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )

        Spacer(Modifier.height(32.dp))
    }
}
