package `in`.satishyadav.dhvani.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.satishyadav.dhvani.data.db.RecordingEntity
import `in`.satishyadav.dhvani.ui.components.formatMsCompact
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RecordingsScreen(
    recordings: List<RecordingEntity>,
    searchQuery: String,
    starredOnly: Boolean,
    currentlyPlayingId: Long?,
    isPlaying: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onToggleStarredFilter: () -> Unit,
    onPlayOrToggle: (RecordingEntity) -> Unit,
    onToggleStar: (RecordingEntity) -> Unit,
    onRename: (RecordingEntity, String) -> Unit,
    onShare: (RecordingEntity) -> Unit,
    onDelete: (RecordingEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var renameTarget by remember { mutableStateOf<RecordingEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<RecordingEntity?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search recordings…") },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.weight(1f)
            )

            FilterChip(
                selected = starredOnly,
                onClick = onToggleStarredFilter,
                label = { Text("Starred") },
                leadingIcon = {
                    Icon(
                        imageVector = if (starredOnly) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (recordings.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = if (searchQuery.isNotBlank() || starredOnly) {
                            "No matching recordings"
                        } else {
                            "No recordings yet"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Recordings saved to Music/Dhvani/ appear here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(recordings, key = { it.id }) { recording ->
                    val isCurrent = currentlyPlayingId == recording.id
                    val isItemPlaying = isCurrent && isPlaying

                    RecordingCard(
                        recording = recording,
                        isCurrent = isCurrent,
                        isPlaying = isItemPlaying,
                        onPlayToggle = { onPlayOrToggle(recording) },
                        onToggleStar = { onToggleStar(recording) },
                        onRenameClick = { renameTarget = recording },
                        onShareClick = { onShare(recording) },
                        onDeleteClick = { deleteTarget = recording }
                    )
                }
            }
        }
    }

    renameTarget?.let { target ->
        RenameRecordingDialog(
            initialBaseName = target.baseName,
            extension = target.extension,
            onConfirm = { newBaseName ->
                onRename(target, newBaseName)
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete Recording?") },
            text = {
                Text("\"${target.displayNameWithExt}\" will be permanently deleted from Music/Dhvani/ and your library.")
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(target)
                        deleteTarget = null
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }
}

@Composable
private fun RecordingCard(
    recording: RecordingEntity,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onPlayToggle: () -> Unit,
    onToggleStar: () -> Unit,
    onRenameClick: () -> Unit,
    onShareClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = if (isCurrent) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (isCurrent) 1.5.dp else 1.dp,
            color = if (isCurrent) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onPlayToggle)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(
                    onClick = onPlayToggle,
                    modifier = Modifier.size(46.dp)
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play"
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = recording.displayNameWithExt,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        FormatBadge(extension = recording.extension, formatLabel = recording.formatLabel)
                    }

                    Text(
                        text = "${formatMsCompact(recording.durationMs)} • ${formatFileSize(recording.sizeBytes)} • ${formatDate(recording.createdAt)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = onToggleStar) {
                    Icon(
                        imageVector = if (recording.isStarred) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "Toggle star",
                        tint = if (recording.isStarred) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            if (recording.waveformPeaks.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                StaticMiniWaveform(
                    peaksSerialized = recording.waveformPeaks,
                    isHighlighted = isCurrent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(20.dp)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CardActionPill(
                    icon = Icons.Rounded.Edit,
                    label = "Rename",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onRenameClick,
                    modifier = Modifier.weight(1f)
                )
                CardActionPill(
                    icon = Icons.Rounded.Share,
                    label = "Share",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onShareClick,
                    modifier = Modifier.weight(1f)
                )
                CardActionPill(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "Delete",
                    tint = MaterialTheme.colorScheme.error,
                    onClick = onDeleteClick,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun FormatBadge(
    extension: String,
    formatLabel: String
) {
    val extUpper = extension.uppercase(Locale.US)
    val labelText = when {
        formatLabel.contains("OPUS Lite", ignoreCase = true) -> "OPUS LITE"
        extUpper == "OGG" -> "OPUS"
        extUpper == "M4A" -> "AAC"
        extUpper == "AWB" -> "AMR-WB"
        else -> extUpper
    }
    val (bg, fg) = when (extUpper) {
        "OGG" -> Color(0xFF1B5E20).copy(alpha = 0.16f) to Color(0xFF2E7D32)
        "M4A" -> Color(0xFF0277BD).copy(alpha = 0.16f) to Color(0xFF0277BD)
        "MP3" -> Color(0xFF6A1B9A).copy(alpha = 0.16f) to Color(0xFF8E24AA)
        "WAV" -> Color(0xFF8C531E).copy(alpha = 0.18f) to Color(0xFF9E5A14)
        "AWB" -> Color(0xFF9A1B2E).copy(alpha = 0.16f) to Color(0xFFB71C1C)
        else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg
    ) {
        Text(
            text = labelText,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun CardActionPill(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(vertical = 7.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = tint
            )
        }
    }
}

@Composable
private fun StaticMiniWaveform(
    peaksSerialized: String,
    isHighlighted: Boolean,
    modifier: Modifier = Modifier
) {
    val values = remember(peaksSerialized) {
        peaksSerialized.split(",")
            .mapNotNull { it.toIntOrNull()?.coerceIn(4, 100)?.div(100f) }
            .ifEmpty { List(24) { 0.25f } }
    }
    val barColor = if (isHighlighted) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
    }

    Canvas(modifier = modifier) {
        val count = values.size.coerceAtLeast(1)
        val step = size.width / count
        val width = (step * 0.56f).coerceAtLeast(2f)
        val midY = size.height / 2f

        values.forEachIndexed { idx, amp ->
            val h = (size.height * amp).coerceAtLeast(3f)
            val x = idx * step + (step - width) / 2f
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x, midY - h / 2f),
                size = Size(width, h),
                cornerRadius = CornerRadius(width / 2f, width / 2f)
            )
        }
    }
}

@Composable
private fun RenameRecordingDialog(
    initialBaseName: String,
    extension: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var baseName by remember(initialBaseName) { mutableStateOf(initialBaseName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Recording") },
        text = {
            OutlinedTextField(
                value = baseName,
                onValueChange = { baseName = it },
                singleLine = true,
                label = { Text("Filename") },
                suffix = {
                    Text(
                        text = ".$extension",
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(baseName) },
                enabled = baseName.trim().isNotEmpty()
            ) {
                Text("Save")
            }
        }
    )
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB", mb)
}

private fun formatDate(epochMs: Long): String {
    val formatter = SimpleDateFormat("MMM dd, yyyy • hh:mm a", Locale.getDefault())
    return formatter.format(Date(epochMs))
}
