package `in`.satishyadav.dhvani.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.recorderDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "dhvani_recorder_preferences"
)

enum class RecordingPipelineMode(val id: String, val label: String) {
    BASIC("basic", "Basic Mode"),
    ADVANCE("advance", "Advance Mode");

    companion object {
        fun fromId(id: String?): RecordingPipelineMode =
            entries.firstOrNull { it.id == id } ?: BASIC
    }
}

enum class AdvanceAudioFormat(
    val id: String,
    val displayName: String,
    val extension: String,
    val mimeType: String,
    val sampleRate: Int,
    val bitrateBps: Int,
    val formatLabel: String,
    val subtitle: String
) {
    OPUS(
        id = "opus",
        displayName = "OPUS",
        extension = "ogg",
        mimeType = "audio/ogg",
        sampleRate = 48000,
        bitrateBps = 64000,
        formatLabel = "OPUS • 64 kbps",
        subtitle = "48 kHz • 64 kbps • High-clarity voice"
    ),
    AAC(
        id = "aac",
        displayName = "AAC",
        extension = "m4a",
        mimeType = "audio/mp4",
        sampleRate = 44100,
        bitrateBps = 128000,
        formatLabel = "AAC • 128 kbps",
        subtitle = "44.1 kHz • 128 kbps • Hardware AAC-LC"
    ),
    MP3(
        id = "mp3",
        displayName = "MP3",
        extension = "mp3",
        mimeType = "audio/mpeg",
        sampleRate = 44100,
        bitrateBps = 128000,
        formatLabel = "MP3 • 128 kbps",
        subtitle = "44.1 kHz • 128 kbps • Native LAME"
    ),
    AMR_WB(
        id = "amr_wb",
        displayName = "AMR-WB",
        extension = "awb",
        mimeType = "audio/amr-wb",
        sampleRate = 16000,
        bitrateBps = 23850,
        formatLabel = "AMR-WB • 23.85 kbps",
        subtitle = "16 kHz • 23.85 kbps • ~175 KB/min"
    ),
    OPUS_LITE(
        id = "opus_lite",
        displayName = "OPUS Lite",
        extension = "ogg",
        mimeType = "audio/ogg",
        sampleRate = 16000,
        bitrateBps = 24000,
        formatLabel = "OPUS Lite • 24 kbps",
        subtitle = "16 kHz • 24 kbps • ~180 KB/min"
    );

    companion object {
        fun fromId(id: String?): AdvanceAudioFormat =
            entries.firstOrNull { it.id == id } ?: OPUS
    }
}

data class RecorderSettings(
    val pipelineMode: RecordingPipelineMode = RecordingPipelineMode.BASIC,
    val advanceFormat: AdvanceAudioFormat = AdvanceAudioFormat.OPUS,
    val noiseCancellationEnabled: Boolean = true,
    val autoGainControlEnabled: Boolean = true
) {
    val activeSampleRate: Int
        get() = when (pipelineMode) {
            RecordingPipelineMode.BASIC -> 48000
            RecordingPipelineMode.ADVANCE -> advanceFormat.sampleRate
        }

    val activeBitrateBps: Int
        get() = when (pipelineMode) {
            RecordingPipelineMode.BASIC -> 64000
            RecordingPipelineMode.ADVANCE -> advanceFormat.bitrateBps
        }

    val activeExtension: String
        get() = when (pipelineMode) {
            RecordingPipelineMode.BASIC -> "ogg"
            RecordingPipelineMode.ADVANCE -> advanceFormat.extension
        }

    val activeFormatLabel: String
        get() = when (pipelineMode) {
            RecordingPipelineMode.BASIC -> "OPUS • 64 kbps"
            RecordingPipelineMode.ADVANCE -> advanceFormat.formatLabel
        }
}

/**
 * Offline DataStore repository for Basic/Advance pipeline, DSP toggles, and output format.
 */
class RecorderPreferencesRepository(private val context: Context) {

    private object Keys {
        val PIPELINE_MODE = stringPreferencesKey("pipeline_mode")
        val ADVANCE_FORMAT = stringPreferencesKey("advance_format")
        val NOISE_CANCELLATION = booleanPreferencesKey("noise_cancellation")
        val AUTO_GAIN_CONTROL = booleanPreferencesKey("auto_gain_control")
    }

    val settings: Flow<RecorderSettings> = context.recorderDataStore.data.map { prefs ->
        RecorderSettings(
            pipelineMode = RecordingPipelineMode.fromId(prefs[Keys.PIPELINE_MODE]),
            advanceFormat = AdvanceAudioFormat.fromId(prefs[Keys.ADVANCE_FORMAT]),
            noiseCancellationEnabled = prefs[Keys.NOISE_CANCELLATION] ?: true,
            autoGainControlEnabled = prefs[Keys.AUTO_GAIN_CONTROL] ?: true
        )
    }

    suspend fun updateSettings(settings: RecorderSettings) {
        context.recorderDataStore.edit { prefs ->
            prefs[Keys.PIPELINE_MODE] = settings.pipelineMode.id
            prefs[Keys.ADVANCE_FORMAT] = settings.advanceFormat.id
            prefs[Keys.NOISE_CANCELLATION] = settings.noiseCancellationEnabled
            prefs[Keys.AUTO_GAIN_CONTROL] = settings.autoGainControlEnabled
        }
    }
}
