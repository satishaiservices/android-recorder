package `in`.satishyadav.dhvani.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import `in`.satishyadav.dhvani.audio.DhvaniAppGraph
import `in`.satishyadav.dhvani.audio.DhvaniPlayerController
import `in`.satishyadav.dhvani.audio.DhvaniRecordingService
import `in`.satishyadav.dhvani.audio.DhvaniRecordingStateHolder
import `in`.satishyadav.dhvani.audio.PlaybackUiState
import `in`.satishyadav.dhvani.audio.RecordingLiveStatus
import `in`.satishyadav.dhvani.data.db.RecordingEntity
import `in`.satishyadav.dhvani.data.preferences.RecorderSettings
import `in`.satishyadav.dhvani.ui.theme.ThemeFamily
import `in`.satishyadav.dhvani.ui.theme.ThemeMode
import `in`.satishyadav.dhvani.ui.theme.ThemePreferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class DhvaniViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val recordingRepository = DhvaniAppGraph.recordingRepository(appContext)
    private val themeRepository = DhvaniAppGraph.themePreferencesRepository(appContext)
    private val settingsRepository = DhvaniAppGraph.recorderPreferencesRepository(appContext)
    private val playerController = DhvaniPlayerController(appContext)

    val themePreferences: StateFlow<ThemePreferences> = themeRepository.themePreferences
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ThemePreferences()
        )

    val recorderSettings: StateFlow<RecorderSettings> = settingsRepository.settings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = RecorderSettings()
        )

    val elapsedMs: StateFlow<Long> = DhvaniRecordingStateHolder.elapsedMs
    val amplitudes: StateFlow<List<Float>> = DhvaniRecordingStateHolder.amplitudes
    val liveRecordingStatus: StateFlow<RecordingLiveStatus> = DhvaniRecordingStateHolder.liveStatus
    val lastSavedRecording: StateFlow<RecordingEntity?> = DhvaniRecordingStateHolder.lastSavedRecording
    val playbackState: StateFlow<PlaybackUiState> = playerController.state

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    private val _starredOnly = MutableStateFlow(false)
    val starredOnly: StateFlow<Boolean> = _starredOnly

    val recordings: StateFlow<List<RecordingEntity>> = combine(_searchQuery, _starredOnly) { q, s ->
        q to s
    }.flatMapLatest { (query, starred) ->
        recordingRepository.observeRecordings(query, starred)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    fun startRecording() {
        playerController.stopAndClear()
        DhvaniRecordingService.start(appContext, recorderSettings.value)
    }

    fun pauseRecording() {
        DhvaniRecordingService.sendAction(appContext, DhvaniRecordingService.ACTION_PAUSE)
    }

    fun resumeRecording() {
        DhvaniRecordingService.sendAction(appContext, DhvaniRecordingService.ACTION_RESUME)
    }

    fun stopAndSaveRecording() {
        DhvaniRecordingService.sendAction(appContext, DhvaniRecordingService.ACTION_STOP)
    }

    fun discardRecording() {
        DhvaniRecordingService.sendAction(appContext, DhvaniRecordingService.ACTION_DELETE)
    }

    fun clearRecordingError() {
        DhvaniRecordingStateHolder.clearError()
    }

    fun clearLastSavedNotice() {
        DhvaniRecordingStateHolder.clearLastSavedNotice()
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun toggleStarredFilter() {
        _starredOnly.value = !_starredOnly.value
    }

    fun playOrToggle(recording: RecordingEntity) {
        playerController.playRecording(recording)
    }

    fun togglePlayPause() {
        playerController.togglePlayPause()
    }

    fun seekTo(positionMs: Long) {
        playerController.seekTo(positionMs)
    }

    fun seekBy(deltaMs: Long) {
        playerController.seekBy(deltaMs)
    }

    fun cyclePlaybackSpeed() {
        playerController.cycleSpeed()
    }

    fun closePlayer() {
        playerController.stopAndClear()
    }

    fun renameRecording(recording: RecordingEntity, newTitle: String) {
        viewModelScope.launch {
            recordingRepository.rename(recording, newTitle)
        }
    }

    fun toggleStar(recording: RecordingEntity) {
        viewModelScope.launch {
            recordingRepository.toggleStar(recording)
        }
    }

    fun deleteRecording(recording: RecordingEntity) {
        if (playbackState.value.activeRecording?.id == recording.id) {
            playerController.stopAndClear()
        }
        viewModelScope.launch {
            recordingRepository.delete(recording)
        }
    }

    fun shareRecording(recording: RecordingEntity) {
        val uri = runCatching { Uri.parse(recording.mediaStoreUri) }.getOrNull()
        if (uri == null) {
            Toast.makeText(appContext, "Audio URI unavailable", Toast.LENGTH_SHORT).show()
            return
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = recording.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, recording.displayNameWithExt)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(shareIntent, "Share ${recording.displayNameWithExt}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(chooser) }
            .onFailure {
                Toast.makeText(appContext, "No app available to share audio", Toast.LENGTH_SHORT).show()
            }
    }

    fun selectThemeFamily(family: ThemeFamily) {
        viewModelScope.launch {
            themeRepository.setThemeFamily(family)
        }
    }

    fun selectThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            themeRepository.setThemeMode(mode)
        }
    }

    fun toggleDayNightInstant(currentlyDark: Boolean) {
        viewModelScope.launch {
            themeRepository.toggleDayNightInstant(currentlyDark)
        }
    }

    fun updateRecorderSettings(settings: RecorderSettings) {
        viewModelScope.launch {
            settingsRepository.updateSettings(settings)
        }
    }

    override fun onCleared() {
        playerController.release()
        super.onCleared()
    }
}
