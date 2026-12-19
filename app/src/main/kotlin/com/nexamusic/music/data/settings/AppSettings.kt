package com.nexamusic.music.data.settings

/**
 * Convenience object that re-exports PlaybackSettings properties so
 * CrossfadeController's `AppSettings.crossfadeSeconds` calls resolve
 * without changing every call site.
 */
object AppSettings {
    val crossfadeSeconds get() = PlaybackSettings.crossfadeSeconds
    val playbackSpeed get() = PlaybackSettings.playbackSpeed
    val effectStyleSpeed get() = PlaybackSettings.effectStyleSpeed
    val effectStylePitch get() = PlaybackSettings.effectStylePitch
    val smartFadeEnabled get() = PlaybackSettings.smartFadeEnabled
    val hookTrimEnabled get() = PlaybackSettings.hookTrimEnabled
    val remixConsoleEnabled get() = PlaybackSettings.remixConsoleEnabled
    val hookWindowSeconds get() = PlaybackSettings.hookWindowSeconds
    val nextDropCountdownSec get() = PlaybackSettings.nextDropCountdownSec
    val djConsoleOpen get() = PlaybackSettings.djConsoleOpen
    val smartMixInProgress get() = PlaybackSettings.smartMixInProgress
    val smartTransitionWindow get() = PlaybackSettings.smartTransitionWindow
    val hookPlayWindow get() = PlaybackSettings.hookPlayWindow
    val smartAnalysis get() = PlaybackSettings.smartAnalysis
    val audioCacheLimitBytes get() = PlaybackSettings.audioCacheLimitBytes

    const val DEFAULT_CACHE_LIMIT_BYTES = 512L * 1024 * 1024
}
