package `in`.satishyadav.dhvani.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.satishyadav.dhvani.data.preferences.RecorderSettings

@Composable
fun AudioSettingsDialog(
    currentSettings: RecorderSettings,
    onSave: (RecorderSettings) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(currentSettings) { mutableStateOf(currentSettings) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = "MP3 Encoding Quality",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "Powered natively by libmp3lame 3.100",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Bitrate (CBR)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(128, 192, 256, 320).forEach { br ->
                        FilterChip(
                            selected = draft.bitrateKbps == br,
                            onClick = { draft = draft.copy(bitrateKbps = br) },
                            label = { Text("${br}k") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text(
                    text = "Sample Rate",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(44100 to "44.1 kHz", 48000 to "48 kHz").forEach { (rate, label) ->
                        FilterChip(
                            selected = draft.sampleRate == rate,
                            onClick = { draft = draft.copy(sampleRate = rate) },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text(
                    text = "Channels",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1 to "Mono", 2 to "Stereo").forEach { (ch, label) ->
                        FilterChip(
                            selected = draft.channels == ch,
                            onClick = { draft = draft.copy(channels = ch) },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text(
                    text = "LAME Psychoacoustic Quality",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(2 to "High (q=2)", 5 to "Balanced (q=5)").forEach { (q, label) ->
                        FilterChip(
                            selected = draft.lameQuality == q,
                            onClick = { draft = draft.copy(lameQuality = q) },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(draft)
                    onDismiss()
                }
            ) {
                Text("Apply")
            }
        }
    )
}
