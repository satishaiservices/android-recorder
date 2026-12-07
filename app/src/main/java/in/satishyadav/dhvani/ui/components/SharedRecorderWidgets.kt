package `in`.satishyadav.dhvani.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.satishyadav.dhvani.audio.RecorderState
import java.util.Locale

@Composable
fun WaveformTimerCard(
    elapsedMs: Long,
    amplitudes: List<Float>,
    recorderState: RecorderState,
    statusPillContent: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            statusPillContent()

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = formatHms(elapsedMs),
                style = MaterialTheme.typography.displaySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(20.dp))

            LiveWaveformCanvas(
                amplitudes = amplitudes,
                isRecording = recorderState == RecorderState.RECORDING,
                isPaused = recorderState == RecorderState.PAUSED,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(116.dp)
            )
        }
    }
}

@Composable
fun LiveWaveformCanvas(
    amplitudes: List<Float>,
    isRecording: Boolean,
    isPaused: Boolean,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val pausedColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
    val idleColor = MaterialTheme.colorScheme.outlineVariant
    val centerLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)

    val bars = if (amplitudes.isEmpty()) List(48) { 0.05f } else amplitudes

    Canvas(modifier = modifier) {
        val barCount = bars.size.coerceAtLeast(1)
        val slotWidth = size.width / barCount
        val barWidth = (slotWidth * 0.56f).coerceAtLeast(3f)
        val midY = size.height / 2f

        drawLine(
            color = centerLineColor,
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = 1.5f
        )

        val barColor = when {
            isRecording -> activeColor
            isPaused -> pausedColor
            else -> idleColor
        }

        bars.forEachIndexed { index, rawAmp ->
            val amp = rawAmp.coerceIn(0.04f, 1f)
            val barHeight = (size.height * 0.88f * amp).coerceAtLeast(6f)
            val x = index * slotWidth + (slotWidth - barWidth) / 2f
            val y = midY - barHeight / 2f
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
fun RecorderTransportControls(
    recorderState: RecorderState,
    hasMicPermission: Boolean,
    onRequestPermission: () -> Unit,
    onStartRecording: () -> Unit,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onStopAndSave: () -> Unit,
    onConfirmDiscard: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDiscardDialog by remember { mutableStateOf(false) }

    if (!hasMicPermission && recorderState == RecorderState.IDLE) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            modifier = modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Microphone Access Required",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Dhvani processes and saves audio strictly on your device. Grant microphone access to start recording.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(onClick = onRequestPermission) {
                    Text("Allow Microphone")
                }
            }
        }
        return
    }

    val isActive = recorderState != RecorderState.IDLE
    val pulseTransition = rememberInfiniteTransition(label = "recordPulse")
    val ringScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ringScale"
    )
    val ringAlpha by pulseTransition.animateFloat(
        initialValue = 0.34f,
        targetValue = 0.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ringAlpha"
    )

    val primaryBg by animateColorAsState(
        targetValue = if (recorderState == RecorderState.RECORDING) {
            MaterialTheme.colorScheme.tertiary
        } else {
            MaterialTheme.colorScheme.primary
        },
        label = "primaryTransportBg"
    )
    val primaryFg by animateColorAsState(
        targetValue = if (recorderState == RecorderState.RECORDING) {
            MaterialTheme.colorScheme.onTertiary
        } else {
            MaterialTheme.colorScheme.onPrimary
        },
        label = "primaryTransportFg"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Delete / Discard active recording button
        FilledTonalIconButton(
            onClick = { showDiscardDialog = true },
            enabled = isActive,
            modifier = Modifier.size(56.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            )
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = "Delete active recording"
            )
        }

        // Primary circular Record / Pause / Resume button with animated pulse ring
        Box(
            modifier = Modifier.size(104.dp),
            contentAlignment = Alignment.Center
        ) {
            if (recorderState == RecorderState.RECORDING) {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .scale(ringScale)
                        .background(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = ringAlpha),
                            shape = CircleShape
                        )
                )
            }

            Surface(
                onClick = {
                    when (recorderState) {
                        RecorderState.IDLE -> onStartRecording()
                        RecorderState.RECORDING -> onPauseRecording()
                        RecorderState.PAUSED -> onResumeRecording()
                    }
                },
                modifier = Modifier.size(82.dp),
                shape = CircleShape,
                color = primaryBg,
                contentColor = primaryFg,
                shadowElevation = 6.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = when (recorderState) {
                            RecorderState.IDLE -> Icons.Rounded.Mic
                            RecorderState.RECORDING -> Icons.Rounded.Pause
                            RecorderState.PAUSED -> Icons.Rounded.PlayArrow
                        },
                        contentDescription = when (recorderState) {
                            RecorderState.IDLE -> "Record"
                            RecorderState.RECORDING -> "Pause"
                            RecorderState.PAUSED -> "Resume"
                        },
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
        }

        // Stop & Save button
        FilledTonalIconButton(
            onClick = onStopAndSave,
            enabled = isActive,
            modifier = Modifier.size(56.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            )
        ) {
            Icon(
                imageVector = Icons.Rounded.Stop,
                contentDescription = "Stop and save"
            )
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Discard Recording?") },
            text = {
                Text("This will abort the active recording and delete the temporary audio buffer.")
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("Keep Recording")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onConfirmDiscard()
                    }
                ) {
                    Text("Discard", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }
}

fun formatHms(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

fun formatMsCompact(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
