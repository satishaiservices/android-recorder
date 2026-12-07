package `in`.satishyadav.dhvani.ui

import android.app.Application
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import `in`.satishyadav.dhvani.audio.DhvaniAppGraph
import `in`.satishyadav.dhvani.audio.DhvaniPlayerController
import `in`.satishyadav.dhvani.audio.PlaybackUiState
import `in`.satishyadav.dhvani.audio.RecordingLiveStatus
import `in`.satishyadav.dhvani.audio.RecordingService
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
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class DhvaniViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val recordingRepository = DhvaniAppGraph.recordingRepository(appContext)
    private val recorderEngine = DhvaniAppGraph.recorderEngine(appContext)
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

    val liveRecordingStatus: StateFlow<RecordingLiveStatus> = recorderEngine.liveStatus
    val lastSavedRecording: StateFlow<RecordingEntity?> = recorderEngine.lastSavedRecording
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

    fun hasRecordPermission(): Boolean = recorderEngine.hasRecordPermission()

    fun startRecording() {
        playerController.stopAndClear()
        RecordingService.start(appContext, recorderSettings.value)
    }

    fun pauseRecording() {
        RecordingService.sendAction(appContext, RecordingService.ACTION_PAUSE)
    }

    fun resumeRecording() {
        RecordingService.sendAction(appContext, RecordingService.ACTION_RESUME)
    }

    fun stopAndSaveRecording() {
        RecordingService.sendAction(appContext, RecordingService.ACTION_STOP)
    }

    fun discardRecording() {
        RecordingService.sendAction(appContext, RecordingService.ACTION_DISCARD)
    }

    fun clearRecordingError() {
        recorderEngine.clearError()
    }

    fun clearLastSavedNotice() {
        recorderEngine.clearLastSavedNotice()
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
            recordingRepository.rename(recording.id, newTitle)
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

    fun exportRecording(recording: RecordingEntity) {
        viewModelScope.launch {
            val result = recordingRepository.exportToPublicStorage(recording)
            val message = if (result.isSuccess) {
                "Exported \"${recording.title}.mp3\" to Recordings/Dhvani"
            } else {
                "Export failed: ${result.exceptionOrNull()?.message ?: "Unknown error"}"
            }
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    fun shareRecording(recording: RecordingEntity) {
        val file = File(recording.filePath)
        if (!file.exists()) {
            Toast.makeText(appContext, "Audio file not found", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/mpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, recording.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(shareIntent, "Share MP3 Recording").apply {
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
