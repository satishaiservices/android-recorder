package `in`.satishyadav.dhvani.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NoiseControlOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.satishyadav.dhvani.audio.RecorderState
import `in`.satishyadav.dhvani.audio.RecordingLiveStatus
import `in`.satishyadav.dhvani.data.preferences.RecorderSettings
import `in`.satishyadav.dhvani.data.preferences.RecordingPipelineMode
import java.util.Locale

@Composable
fun RecorderScreen(
    elapsedMs: Long,
    amplitudes: List<Float>,
    liveStatus: RecordingLiveStatus,
    settings: RecorderSettings,
    hasMicPermission: Boolean,
    onRequestPermission: () -> Unit,
    onUpdateSettings: (RecorderSettings) -> Unit,
    onStartRecording: () -> Unit,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onStopAndSave: () -> Unit,
    onDiscard: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeMode = if (liveStatus.state == RecorderState.IDLE) {
        settings.pipelineMode
    } else {
        liveStatus.pipelineMode
    }
    val activeFormatLabel = if (liveStatus.state == RecorderState.IDLE) {
        settings.activeFormatLabel
    } else {
        liveStatus.formatLabel
    }
    val activeExt = if (liveStatus.state == RecorderState.IDLE) {
        settings.activeExtension
    } else {
        liveStatus.extension
    }

    val pulseTransition = rememberInfiniteTransition(label = "micPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Pipeline selector + Format / DSP status
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (liveStatus.state == RecorderState.IDLE) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RecordingPipelineMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.pipelineMode == mode,
                            onClick = { onUpdateSettings(settings.copy(pipelineMode = mode)) },
                            label = { Text(mode.label) }
                        )
                    }
                }
            }

            Surface(
                onClick = { if (liveStatus.state == RecorderState.IDLE) onOpenSettings() },
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${activeMode.label} • $activeFormatLabel (.$activeExt)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (activeMode == RecordingPipelineMode.ADVANCE) {
                val ncActive = if (liveStatus.state == RecorderState.IDLE) {
                    settings.noiseCancellationEnabled
                } else {
                    liveStatus.noiseCancellationActive
                }
                val agcActive = if (liveStatus.state == RecorderState.IDLE) {
                    settings.autoGainControlEnabled
                } else {
                    liveStatus.agcActive
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NoiseControlOff,
                        contentDescription = null,
                        tint = if (ncActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(15.dp)
                    )
                    val ncLabel = when {
                        !ncActive -> "NC Off"
                        liveStatus.spectralGateFallbackActive -> "Spectral Gate NC"
                        else -> "Multi-Mic NC"
                    }
                    val agcLabel = if (agcActive) "AGC On" else "AGC Off"
                    Text(
                        text = "$ncLabel • $agcLabel",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Text(
                    text = when (liveStatus.state) {
                        RecorderState.IDLE -> "Saves directly to Music/Dhvani/ as YYYYMMDD_REC0xx.ogg"
                        RecorderState.RECORDING -> "Recording hardware OGG/OPUS…"
                        RecorderState.PAUSED -> "Paused • Tap resume or stop to save"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (liveStatus.state == RecorderState.RECORDING) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center
                )
            }
        }

        // Timer + Live Waveform Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = formatElapsedDetailed(elapsedMs),
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(22.dp))

                LiveWaveformVisualizer(
                    amplitudes = amplitudes,
                    isRecording = liveStatus.state == RecorderState.RECORDING,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(112.dp)
                )
            }
        }

        // Controls or Permission Request
        if (!hasMicPermission && liveStatus.state == RecorderState.IDLE) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Microphone Access Needed",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Dhvani records and encodes 100% offline on your device. Grant microphone access to begin.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Button(onClick = onRequestPermission) {
                        Text("Allow Microphone")
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (liveStatus.state != RecorderState.IDLE) {
                    OutlinedIconButton(
                        onClick = onDiscard,
                        modifier = Modifier.size(56.dp),
                        shape = CircleShape
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete active recording",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.size(56.dp))
                }

                val buttonContainerColor by animateColorAsState(
                    targetValue = if (liveStatus.state == RecorderState.IDLE) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    label = "recordButtonColor"
                )
                val buttonContentColor by animateColorAsState(
                    targetValue = if (liveStatus.state == RecorderState.IDLE) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onError
                    },
                    label = "recordIconColor"
                )

                Box(contentAlignment = Alignment.Center) {
                    val outerSize = if (liveStatus.state == RecorderState.RECORDING) {
                        (88f * pulseScale).dp
                    } else {
                        88.dp
                    }
                    Surface(
                        onClick = {
                            if (liveStatus.state == RecorderState.IDLE) {
                                onStartRecording()
                            } else {
                                onStopAndSave()
                            }
                        },
                        modifier = Modifier.size(outerSize),
                        shape = CircleShape,
                        color = buttonContainerColor,
                        contentColor = buttonContentColor,
                        shadowElevation = 6.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (liveStatus.state == RecorderState.IDLE) {
                                    Icons.Rounded.Mic
                                } else {
                                    Icons.Rounded.Stop
                                },
                                contentDescription = if (liveStatus.state == RecorderState.IDLE) {
                                    "Start recording"
                                } else {
                                    "Stop and save recording"
                                },
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                }

                if (liveStatus.state != RecorderState.IDLE) {
                    FilledTonalIconButton(
                        onClick = {
                            if (liveStatus.state == RecorderState.RECORDING) {
                                onPauseRecording()
                            } else {
                                onResumeRecording()
                            }
                        },
                        modifier = Modifier.size(56.dp),
                        shape = CircleShape
                    ) {
                        Icon(
                            imageVector = if (liveStatus.state == RecorderState.RECORDING) {
                                Icons.Rounded.Pause
                            } else {
                                Icons.Rounded.PlayArrow
                            },
                            contentDescription = if (liveStatus.state == RecorderState.RECORDING) {
                                "Pause recording"
                            } else {
                                "Resume recording"
                            }
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.size(56.dp))
                }
            }
        }
    }
}

@Composable
private fun LiveWaveformVisualizer(
    amplitudes: List<Float>,
    isRecording: Boolean,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val idleColor = MaterialTheme.colorScheme.outlineVariant
    val centerLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)

    val bars = if (amplitudes.isEmpty()) List(48) { 0.05f } else amplitudes

    Canvas(modifier = modifier) {
        val barCount = bars.size.coerceAtLeast(1)
        val slotWidth = size.width / barCount
        val barWidth = (slotWidth * 0.58f).coerceAtLeast(3f)
        val midY = size.height / 2f

        drawLine(
            color = centerLineColor,
            start = Offset(0f, midY),
            end = Offset(size.width, midY),
            strokeWidth = 1.5f
        )

        bars.forEachIndexed { index, rawAmp ->
            val amp = rawAmp.coerceIn(0.04f, 1f)
            val barHeight = (size.height * 0.88f * amp).coerceAtLeast(6f)
            val x = index * slotWidth + (slotWidth - barWidth) / 2f
            val y = midY - barHeight / 2f
            drawRoundRect(
                color = if (isRecording) activeColor else idleColor,
                topLeft = Offset(x, y),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

private fun formatElapsedDetailed(ms: Long): String {
    val clamped = ms.coerceAtLeast(0L)
    val totalSeconds = clamped / 1000L
    val tenths = (clamped % 1000L) / 100L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d.%d", hours, minutes, seconds, tenths)
    } else {
        String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
    }
}
