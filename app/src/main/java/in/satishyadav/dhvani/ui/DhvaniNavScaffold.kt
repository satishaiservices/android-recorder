package `in`.satishyadav.dhvani.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.satishyadav.dhvani.audio.ConversionStatus
import `in`.satishyadav.dhvani.audio.RecorderState
import `in`.satishyadav.dhvani.data.preferences.RecordingPipelineMode
import `in`.satishyadav.dhvani.ui.components.AboutDialog
import `in`.satishyadav.dhvani.ui.components.AudioConverterSheet
import `in`.satishyadav.dhvani.ui.components.InlineAudioPlayer
import `in`.satishyadav.dhvani.ui.screens.AdvanceRecorderScreen
import `in`.satishyadav.dhvani.ui.screens.BasicRecorderScreen
import `in`.satishyadav.dhvani.ui.screens.RecordingsScreen
import `in`.satishyadav.dhvani.ui.theme.DhvaniTheme
import `in`.satishyadav.dhvani.ui.theme.ThemePickerDialog
import `in`.satishyadav.dhvani.ui.theme.resolveIsDarkTheme

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DhvaniNavScaffold(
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
    val haptics = LocalHapticFeedback.current

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showThemeDialog by rememberSaveable { mutableStateOf(false) }
    var showConverterSheet by rememberSaveable { mutableStateOf(false) }
    var showAboutDialog by rememberSaveable { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }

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
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Dhvani",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                            PipelineSegmentedPill(
                                selectedMode = recorderSettings.pipelineMode,
                                enabled = liveStatus.state == RecorderState.IDLE,
                                onSelectMode = { mode ->
                                    viewModel.updateRecorderSettings(
                                        recorderSettings.copy(pipelineMode = mode)
                                    )
                                    selectedTab = 0
                                }
                            )
                        }
                    },
                    actions = {
                        // Quick Day/Night toggle on tap; ThemePickerDialog on long-press
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = { viewModel.toggleDayNightInstant(isCurrentlyDark) },
                                    onLongClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        showThemeDialog = true
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isCurrentlyDark) {
                                    Icons.Rounded.LightMode
                                } else {
                                    Icons.Rounded.DarkMode
                                },
                                contentDescription = "Toggle Day/Night (hold for theme families)",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }

                        IconButton(
                            onClick = { showAboutDialog = true },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = "About Dhvani"
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { overflowExpanded = true },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Theme & more options"
                                )
                            }
                            DropdownMenu(
                                expanded = overflowExpanded,
                                onDismissRequest = { overflowExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Themes (${themePrefs.family.displayName})") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Palette, contentDescription = null)
                                    },
                                    onClick = {
                                        overflowExpanded = false
                                        showThemeDialog = true
                                    }
                                )
                            }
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
                        InlineAudioPlayer(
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
                                Icon(Icons.Rounded.Mic, contentDescription = "Recorder")
                            },
                            label = { Text("Recorder") }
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
                    0 -> when (recorderSettings.pipelineMode) {
                        RecordingPipelineMode.BASIC -> BasicRecorderScreen(
                            elapsedMs = elapsedMs,
                            amplitudes = amplitudes,
                            recorderState = liveStatus.state,
                            hasMicPermission = hasMicPermission,
                            onRequestPermission = onRequestMicPermission,
                            onStartRecording = viewModel::startRecording,
                            onPauseRecording = viewModel::pauseRecording,
                            onResumeRecording = viewModel::resumeRecording,
                            onStopAndSave = viewModel::stopAndSaveRecording,
                            onDiscard = viewModel::discardRecording
                        )
                        RecordingPipelineMode.ADVANCE -> AdvanceRecorderScreen(
                            elapsedMs = elapsedMs,
                            amplitudes = amplitudes,
                            liveStatus = liveStatus,
                            settings = recorderSettings,
                            hasMicPermission = hasMicPermission,
                            onRequestPermission = onRequestMicPermission,
                            onUpdateSettings = viewModel::updateRecorderSettings,
                            onOpenConverterSheet = { showConverterSheet = true },
                            onStartRecording = viewModel::startRecording,
                            onPauseRecording = viewModel::pauseRecording,
                            onResumeRecording = viewModel::resumeRecording,
                            onStopAndSave = viewModel::stopAndSaveRecording,
                            onDiscard = viewModel::discardRecording
                        )
                    }
                    1 -> RecordingsScreen(
                        recordings = recordings,
                        searchQuery = searchQuery,
                        starredOnly = starredOnly,
                        currentlyPlayingId = currentlyPlayingId,
                        isPlaying = isPlaying,
                        onSearchQueryChange = viewModel::updateSearchQuery,
                        onToggleStarredFilter = viewModel::toggleStarredFilter,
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

        if (showConverterSheet) {
            AudioConverterSheet(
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
                onDismiss = { showConverterSheet = false }
            )
        }

        if (showAboutDialog) {
            AboutDialog(onDismiss = { showAboutDialog = false })
        }
    }
}

@Composable
private fun PipelineSegmentedPill(
    selectedMode: RecordingPipelineMode,
    enabled: Boolean,
    onSelectMode: (RecordingPipelineMode) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val modes = listOf(
                RecordingPipelineMode.BASIC to "Basic",
                RecordingPipelineMode.ADVANCE to "Advance"
            )
            modes.forEach { (mode, shortLabel) ->
                val selected = selectedMode == mode
                Surface(
                    onClick = { if (enabled) onSelectMode(mode) },
                    enabled = enabled,
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                ) {
                    Text(
                        text = shortLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}
