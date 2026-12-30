package com.nexamusic.music.autodj

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AutonomousDjUiState(
    val selectedGenres: Set<DjGenre> = setOf(DjGenre.AMAPIANO),
    val style: DjMixStyle = DjMixStyle.AI_CREATIVE,
    val energy: DjEnergy = DjEnergy.BALANCED,
    val duration: DjDuration = DjDuration.MIN_60,
    val includeHype: Boolean = true,
    val preferLocalLibrary: Boolean = false,
    val isWorking: Boolean = false,
    val isRunning: Boolean = false,
    val progress: String = "Choose your music and let the AI DJ take over.",
    val error: String? = null
)

class AutonomousDjViewModel(private val host: AutonomousDjHost) : ViewModel() {
    private val _ui = MutableStateFlow(AutonomousDjUiState())
    val ui: StateFlow<AutonomousDjUiState> = _ui.asStateFlow()
    val playback = host.playback

    fun toggleGenre(genre: DjGenre) {
        val current = _ui.value.selectedGenres
        _ui.value = _ui.value.copy(
            selectedGenres = if (genre in current) current - genre else current + genre,
            error = null
        )
    }
    fun setStyle(value: DjMixStyle) { _ui.value = _ui.value.copy(style = value) }
    fun setEnergy(value: DjEnergy) { _ui.value = _ui.value.copy(energy = value) }
    fun setDuration(value: DjDuration) { _ui.value = _ui.value.copy(duration = value) }
    fun setHype(value: Boolean) { _ui.value = _ui.value.copy(includeHype = value) }
    fun setLocalOnly(value: Boolean) { _ui.value = _ui.value.copy(preferLocalLibrary = value) }

    fun start() {
        val state = _ui.value
        if (state.selectedGenres.isEmpty()) {
            _ui.value = state.copy(error = "Choose at least one music genre.")
            return
        }
        if (state.isWorking) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isWorking = true, error = null, progress = "Starting your AI DJ…")
            try {
                val config = AutonomousDjConfig(
                    genres = state.selectedGenres,
                    style = state.style,
                    energy = state.energy,
                    duration = state.duration,
                    includeHype = state.includeHype,
                    preferLocalLibrary = state.preferLocalLibrary
                )
                val count = host.discoverSelectQueueAndStart(config) { message ->
                    _ui.value = _ui.value.copy(progress = message)
                }
                if (count <= 0) {
                    _ui.value = _ui.value.copy(
                        isWorking = false,
                        isRunning = false,
                        error = "No playable songs were found. Check your music library or connected music source."
                    )
                } else {
                    _ui.value = _ui.value.copy(
                        isWorking = false,
                        isRunning = true,
                        progress = "AI DJ is mixing $count selected tracks."
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                _ui.value = _ui.value.copy(
                    isWorking = false,
                    isRunning = false,
                    error = t.message ?: "The AI DJ could not start. Check music-source access and try again."
                )
            }
        }
    }

    fun stop() = viewModelScope.launch {
        host.stop()
        _ui.value = _ui.value.copy(isRunning = false, isWorking = false, progress = "AI DJ stopped.")
    }
    fun pause() = viewModelScope.launch { host.pause() }
    fun resume() = viewModelScope.launch { host.resume() }
    fun next() = viewModelScope.launch { host.skipNext() }
}
