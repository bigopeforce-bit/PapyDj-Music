/**
 * NexaMusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.nexamusic.music

import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Rational
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.nexamusic.music.constants.AppLanguageKey
import com.nexamusic.music.constants.DisableScreenshotKey
import com.nexamusic.music.constants.LyricsOnlyPipKey
import com.nexamusic.music.constants.SYSTEM_DEFAULT
import com.nexamusic.music.constants.StopMusicOnTaskClearKey
import com.nexamusic.music.db.MusicDatabase
import com.nexamusic.music.history.HistoryLocalDataSource
import com.nexamusic.music.playback.DownloadUtil
import com.nexamusic.music.playback.MusicService
import com.nexamusic.music.playback.PlaybackServiceConnector
import com.nexamusic.music.playback.PlayerConnection
import com.nexamusic.music.utils.SyncUtils
import com.nexamusic.music.utils.dataStore
import com.nexamusic.music.utils.get
import com.nexamusic.music.utils.setAppLocale
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PLAY_INTRO = "com.nexamusic.music.extra.PLAY_INTRO"
        internal const val ACTION_SEARCH = "com.nexamusic.music.action.SEARCH"
        internal const val ACTION_LIBRARY = "com.nexamusic.music.action.LIBRARY"
    }

    @Inject
    lateinit var database: dagger.Lazy<MusicDatabase>

    @Inject
    lateinit var downloadUtil: dagger.Lazy<DownloadUtil>

    @Inject
    lateinit var syncUtils: dagger.Lazy<SyncUtils>

    @Inject
    lateinit var historyDataSource: dagger.Lazy<HistoryLocalDataSource>

    @Inject
    lateinit var listenTogetherManager: dagger.Lazy<com.nexamusic.music.listentogether.ListenTogetherManager>

    @Inject
    lateinit var partyManager: dagger.Lazy<com.nexamusic.music.jam.JamManager>

    @Inject
    lateinit var playbackServiceConnector: PlaybackServiceConnector

    private var pendingIntent: Intent? = null

    private var playerConnection by mutableStateOf<PlayerConnection?>(null)
    private var activityStarted = false
    private var stopMusicOnTaskClear = false
    private var pendingPlaybackBind: Runnable? = null
    private var pipSyncJob: kotlinx.coroutines.Job? = null

    override fun onStart() {
        super.onStart()
        activityStarted = true
        lifecycleScope.launch {
            // Do not create the playback service until Application has restored preferences.
            (application as App).awaitStartupPreferences()
            if (!activityStarted) return@launch
            if (MusicService.isRunning) {
                bindPlaybackService()
            } else {
                val bind = Runnable {
                    pendingPlaybackBind = null
                    if (activityStarted) bindPlaybackService()
                }
                pendingPlaybackBind = bind
                window.decorView.postDelayed(bind, 32L)
            }
        }
    }

    override fun onStop() {
        activityStarted = false
        pendingPlaybackBind?.let(window.decorView::removeCallbacks)
        pendingPlaybackBind = null
        playbackServiceConnector.unbind(this)
        super.onStop()
    }

    private fun bindPlaybackService() {
        // The service promotes itself when bound, so bind only while this activity is visible.
        playbackServiceConnector.bind(this, lifecycleScope) { connection ->
            playerConnection = connection
            pipSyncJob?.cancel()
            val activeConnection = connection ?: run {
                syncPictureInPictureParams(false)
                return@bind
            }
            pipSyncJob = lifecycleScope.launch {
                activeConnection.isPlaying.collect { playing ->
                    syncPictureInPictureParams(playing)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Handle back navigation here; swiping the task away is handled by the service.
        if (stopMusicOnTaskClear &&
            playerConnection?.isPlaying?.value == true &&
            isFinishing
        ) {
            // onStop already unbound the connection; only stop the service here.
            stopService(Intent(this, MusicService::class.java))
            playerConnection = null
        }
    }

    internal fun takePendingIntent(): Intent? {
        val current = pendingIntent
        pendingIntent = null
        return current
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Retain the intent until Compose's listener is ready to handle it.
        pendingIntent = intent
    }

    @SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
    @OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            com.nexamusic.music.ui.component.MenuAnchor.lastDown =
                androidx.compose.ui.geometry.Offset(ev.x, ev.y)
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_LTR
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // Cold launch from the launcher only (WelcomeActivity hands off with this extra);
        // notification/deep-link opens go straight to the app.
        val playIntro = savedInstanceState == null && intent.getBooleanExtra(EXTRA_PLAY_INTRO, false)
        setContent {
            var showIntro by rememberSaveable { mutableStateOf(playIntro) }
            Box(Modifier.fillMaxSize()) {
                // While the boot intro plays, show only the dark intro so the
                // light Home background does not flash as a plain white page
                // before the animation startup.
                if (showIntro) {
                    com.nexamusic.music.ui.component.NexaMusicIntro(onFinished = { showIntro = false })
                } else {
                    AppRootContent(
                        activity = this@MainActivity,
                        intentRouter = deepLinkRouter,
                        playerConnection = playerConnection,
                        database = database,
                        downloadUtil = downloadUtil,
                        syncUtils = syncUtils,
                        historyDataSource = historyDataSource,
                    )
                }
            }
        }

        lifecycleScope.launch {
            // Apply settings after first frame; don't block UI on DataStore/account hydration.
            (application as App).awaitStartupPreferences()
            val settings = dataStore.data.first()
            stopMusicOnTaskClear = settings[StopMusicOnTaskClearKey] ?: false

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                val locale = settings[AppLanguageKey]
                    ?.takeUnless { it == SYSTEM_DEFAULT }
                    ?.let { Locale.forLanguageTag(it) }
                    ?: Locale.getDefault()
                setAppLocale(this@MainActivity, locale)
            }

            dataStore.data
                .map { it[DisableScreenshotKey] ?: false }
                .distinctUntilChanged()
                .collectLatest {
                    if (it) {
                        window.setFlags(
                            WindowManager.LayoutParams.FLAG_SECURE,
                            WindowManager.LayoutParams.FLAG_SECURE,
                        )
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }
        }

        lifecycleScope.launch {
            dataStore.data
                .map { it[LyricsOnlyPipKey] ?: false }
                .distinctUntilChanged()
                .collectLatest {
                    syncPictureInPictureParams(playerConnection?.isPlaying?.value == true)
                }
        }
    }

    internal val deepLinkRouter by lazy {
        AppIntentRouter(this, { playerConnection }, listenTogetherManager, partyManager)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        maybeEnterPictureInPicture()
    }

    private fun pictureInPictureParams(playing: Boolean): PictureInPictureParams {
        val lyricsOnly = dataStore.get(LyricsOnlyPipKey, false)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(if (lyricsOnly) 18 else 16, 9))
            .setSeamlessResizeEnabled(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(playing)
        }
        return builder.build()
    }

    private fun syncPictureInPictureParams(playing: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || isInPictureInPictureMode) return
        runCatching { setPictureInPictureParams(pictureInPictureParams(playing)) }
    }

    private fun maybeEnterPictureInPicture() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (isInPictureInPictureMode) return
        val playing = playerConnection?.isPlaying?.value == true
        Log.d("PapyDjPiP", "onUserLeaveHint playing=$playing conn=${playerConnection != null}")
        if (!playing) return
        val params = pictureInPictureParams(playing)
        runCatching {
            enterPictureInPictureMode(params)
            Log.d("PapyDjPiP", "enterPictureInPictureMode ok")
        }.onFailure {
            Log.w("PapyDjPiP", "enterPictureInPictureMode failed", it)
        }
    }
}
