package `in`.satishyadav.dhvani.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.recorderDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "dhvani_recorder_preferences"
)

data class RecorderSettings(
    val sampleRate: Int = 44100,
    val bitrateKbps: Int = 192,
    val channels: Int = 1,
    val lameQuality: Int = 2
)

/**
 * Offline DataStore repository for MP3 encoding parameters.
 */
class RecorderPreferencesRepository(private val context: Context) {

    private object Keys {
        val SAMPLE_RATE = intPreferencesKey("sample_rate")
        val BITRATE_KBPS = intPreferencesKey("bitrate_kbps")
        val CHANNELS = intPreferencesKey("channels")
        val LAME_QUALITY = intPreferencesKey("lame_quality")
    }

    val settings: Flow<RecorderSettings> = context.recorderDataStore.data.map { prefs ->
        RecorderSettings(
            sampleRate = prefs[Keys.SAMPLE_RATE] ?: 44100,
            bitrateKbps = prefs[Keys.BITRATE_KBPS] ?: 192,
            channels = prefs[Keys.CHANNELS] ?: 1,
            lameQuality = prefs[Keys.LAME_QUALITY] ?: 2
        )
    }

    suspend fun updateSettings(settings: RecorderSettings) {
        context.recorderDataStore.edit { prefs ->
            prefs[Keys.SAMPLE_RATE] = settings.sampleRate
            prefs[Keys.BITRATE_KBPS] = settings.bitrateKbps
            prefs[Keys.CHANNELS] = settings.channels
            prefs[Keys.LAME_QUALITY] = settings.lameQuality
        }
    }
}
