package `in`.satishyadav.dhvani.audio

import android.content.Context
import `in`.satishyadav.dhvani.data.db.DhvaniDatabase
import `in`.satishyadav.dhvani.data.preferences.RecorderPreferencesRepository
import `in`.satishyadav.dhvani.data.repository.RecordingRepository
import `in`.satishyadav.dhvani.ui.theme.ThemePreferencesRepository

/**
 * Lightweight, offline-only dependency graph shared between Activity, ViewModel, and Service.
 */
object DhvaniAppGraph {
    @Volatile
    private var db: DhvaniDatabase? = null

    @Volatile
    private var recordingRepo: RecordingRepository? = null

    @Volatile
    private var engine: AudioRecorderEngine? = null

    @Volatile
    private var themePrefs: ThemePreferencesRepository? = null

    @Volatile
    private var recorderPrefs: RecorderPreferencesRepository? = null

    fun database(context: Context): DhvaniDatabase =
        db ?: synchronized(this) {
            db ?: DhvaniDatabase.getInstance(context.applicationContext).also { db = it }
        }

    fun recordingRepository(context: Context): RecordingRepository =
        recordingRepo ?: synchronized(this) {
            recordingRepo ?: RecordingRepository(
                context = context.applicationContext,
                dao = database(context).recordingDao()
            ).also { recordingRepo = it }
        }

    fun recorderEngine(context: Context): AudioRecorderEngine =
        engine ?: synchronized(this) {
            engine ?: AudioRecorderEngine(
                context = context.applicationContext,
                repository = recordingRepository(context)
            ).also { engine = it }
        }

    fun themePreferencesRepository(context: Context): ThemePreferencesRepository =
        themePrefs ?: synchronized(this) {
            themePrefs ?: ThemePreferencesRepository(context.applicationContext)
                .also { themePrefs = it }
        }

    fun recorderPreferencesRepository(context: Context): RecorderPreferencesRepository =
        recorderPrefs ?: synchronized(this) {
            recorderPrefs ?: RecorderPreferencesRepository(context.applicationContext)
                .also { recorderPrefs = it }
        }
}
