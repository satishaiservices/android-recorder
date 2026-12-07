package `in`.satishyadav.dhvani.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.satishyadav.dhvani.audio.ConversionStatus
import `in`.satishyadav.dhvani.ui.components.AboutDialog
import `in`.satishyadav.dhvani.ui.components.AudioConverterDialog
import `in`.satishyadav.dhvani.ui.components.AudioSettingsDialog
import `in`.satishyadav.dhvani.ui.components.DhvaniPlayerBar
import `in`.satishyadav.dhvani.ui.screens.RecorderScreen
import `in`.satishyadav.dhvani.ui.screens.RecordingsScreen
import `in`.satishyadav.dhvani.ui.theme.DhvaniTheme
import `in`.satishyadav.dhvani.ui.theme.ThemeMode
import `in`.satishyadav.dhvani.ui.theme.ThemePickerDialog
import `in`.satishyadav.dhvani.ui.theme.resolveIsDarkTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DhvaniApp(
    viewModel: DhvaniViewModel,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit
) {
    val themePrefs by viewModel.themePreferences.collectAsStateWithLifecycle()
    val recorderSettings by viewModel.recorderSettings.collectAsStateWithLifecycle()
    val elapsedMs by viewModel.elapsedMs.collectAsStateWithLifecycle()
    val amplitudes by viewModel.amplitudes.collectAsStateWithLifecycle()
    val liveStatus by viewModel.liveRecordingStatus.collectAsStateWithLifecycle()
    val lastSaved by viewModel.lastSavedRecording.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val starredOnly by viewModel.starredOnly.collectAsStateWithLifecycle()

    val activePlaybackRecording by viewModel.activePlaybackRecording.collectAsStateWithLifecycle()
    val currentlyPlayingId by viewModel.currentlyPlayingId.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val currentPositionMs by viewModel.currentPositionMs.collectAsStateWithLifecycle()
    val totalDurationMs by viewModel.totalDurationMs.collectAsStateWithLifecycle()
    val playbackSpeed by viewModel.playbackSpeed.collectAsStateWithLifecycle()

    val conversionProgress by viewModel.conversionProgress.collectAsStateWithLifecycle()
    val conversionStatus by viewModel.conversionStatus.collectAsStateWithLifecycle()

    val isCurrentlyDark = resolveIsDarkTheme(themePrefs.mode)
    val snackbarHostState = remember { SnackbarHostState() }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showThemeDialog by rememberSaveable { mutableStateOf(false) }
    var showSettingsDialog by rememberSaveable { mutableStateOf(false) }
    var showConverterDialog by rememberSaveable { mutableStateOf(false) }
    var showAboutDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(liveStatus.errorMessage) {
        val msg = liveStatus.errorMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            viewModel.clearRecordingError()
        }
    }

    LaunchedEffect(lastSaved) {
        val saved = lastSaved
        if (saved != null) {
            val result = snackbarHostState.showSnackbar(
                message = "Saved ${saved.displayNameWithExt} to Music/Dhvani/",
                actionLabel = "Play",
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                selectedTab = 1
                viewModel.playOrToggle(saved)
            }
            viewModel.clearLastSavedNotice()
        }
    }

    DhvaniTheme(
        themeFamily = themePrefs.family,
        themeMode = themePrefs.mode,
        isDarkOverride = isCurrentlyDark
    ) {
        val activeVariantName = if (isCurrentlyDark) {
            themePrefs.family.nightName
        } else {
            themePrefs.family.dayName
        }
        val modeSuffix = if (themePrefs.mode == ThemeMode.AUTO) " • Auto" else ""

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "Dhvani",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${themePrefs.family.displayName} · $activeVariantName$modeSuffix",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.toggleDayNightInstant(isCurrentlyDark) }) {
                            Icon(
                                imageVector = if (isCurrentlyDark) {
                                    Icons.Rounded.LightMode
                                } else {
                                    Icons.Rounded.DarkMode
                                },
                                contentDescription = if (isCurrentlyDark) {
                                    "Switch to Daylight theme"
                                } else {
                                    "Switch to Night theme"
                                }
                            )
                        }
                        IconButton(onClick = { showConverterDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = "Audio format converter"
                            )
                        }
                        IconButton(onClick = { showThemeDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = "Theme families"
                            )
                        }
                        IconButton(onClick = { showSettingsDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Recording pipeline & audio settings"
                            )
                        }
                        IconButton(onClick = { showAboutDialog = true }) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = "About Dhvani"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            },
            bottomBar = {
                Column {
                    if (activePlaybackRecording != null) {
                        DhvaniPlayerBar(
                            activeRecording = activePlaybackRecording,
                            isPlaying = isPlaying,
                            currentPositionMs = currentPositionMs,
                            totalDurationMs = totalDurationMs,
                            playbackSpeed = playbackSpeed,
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onSeekTo = viewModel::seekTo,
                            onSeekBy = viewModel::seekBy,
                            onCycleSpeed = viewModel::cyclePlaybackSpeed,
                            onClose = viewModel::closePlayer
                        )
                    }
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        NavigationBarItem(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            icon = {
                                Icon(Icons.Rounded.Mic, contentDescription = "Record")
                            },
                            label = { Text("Record") }
                        )
                        NavigationBarItem(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (recordings.isNotEmpty()) {
                                            Badge { Text("${recordings.size}") }
                                        }
                                    }
                                ) {
                                    Icon(
                                        Icons.Rounded.LibraryMusic,
                                        contentDescription = "Recordings"
                                    )
                                }
                            },
                            label = { Text("Recordings") }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (selectedTab) {
                    0 -> RecorderScreen(
                        elapsedMs = elapsedMs,
                        amplitudes = amplitudes,
                        liveStatus = liveStatus,
                        settings = recorderSettings,
                        hasMicPermission = hasMicPermission,
                        onRequestPermission = onRequestMicPermission,
                        onUpdateSettings = viewModel::updateRecorderSettings,
                        onStartRecording = viewModel::startRecording,
                        onPauseRecording = viewModel::pauseRecording,
                        onResumeRecording = viewModel::resumeRecording,
                        onStopAndSave = viewModel::stopAndSaveRecording,
                        onDiscard = viewModel::discardRecording,
                        onOpenSettings = { showSettingsDialog = true }
                    )
                    1 -> RecordingsScreen(
                        recordings = recordings,
                        searchQuery = searchQuery,
                        starredOnly = starredOnly,
                        currentlyPlayingId = currentlyPlayingId,
                        isPlaying = isPlaying,
                        onSearchQueryChange = viewModel::updateSearchQuery,
                        onToggleStarredFilter = viewModel::toggleStarredFilter,
                        onOpenConverter = { showConverterDialog = true },
                        onPlayOrToggle = viewModel::playOrToggle,
                        onToggleStar = viewModel::toggleStar,
                        onRename = viewModel::renameRecording,
                        onShare = viewModel::shareRecording,
                        onDelete = viewModel::deleteRecording
                    )
                }
            }
        }

        if (showThemeDialog) {
            ThemePickerDialog(
                currentFamily = themePrefs.family,
                currentMode = themePrefs.mode,
                isCurrentlyDark = isCurrentlyDark,
                onSelectFamily = viewModel::selectThemeFamily,
                onSelectMode = viewModel::selectThemeMode,
                onDismiss = { showThemeDialog = false }
            )
        }

        if (showSettingsDialog) {
            AudioSettingsDialog(
                currentSettings = recorderSettings,
                onSave = viewModel::updateRecorderSettings,
                onDismiss = { showSettingsDialog = false }
            )
        }

        if (showConverterDialog) {
            AudioConverterDialog(
                progress = conversionProgress,
                status = conversionStatus,
                onStartConversion = viewModel::convertAudioFile,
                onResetStatus = viewModel::resetConversionStatus,
                onPlayConverted = {
                    val converted = (conversionStatus as? ConversionStatus.Success)?.recording
                    if (converted != null) {
                        selectedTab = 1
                        viewModel.playOrToggle(converted)
                    }
                },
                onDismiss = { showConverterDialog = false }
            )
        }

        if (showAboutDialog) {
            AboutDialog(onDismiss = { showAboutDialog = false })
        }
    }
}
