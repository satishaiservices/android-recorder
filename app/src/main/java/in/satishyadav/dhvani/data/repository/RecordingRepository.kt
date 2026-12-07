package `in`.satishyadav.dhvani.data.repository

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import `in`.satishyadav.dhvani.data.db.RecordingDao
import `in`.satishyadav.dhvani.data.db.RecordingEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class RecordingRepository(
    private val context: Context,
    private val dao: RecordingDao
) {
    fun observeAllRecordings(): Flow<List<RecordingEntity>> =
        dao.observeAllRecordings()

    fun observeRecordings(query: String, starredOnly: Boolean): Flow<List<RecordingEntity>> =
        dao.observeFilteredRecordings(query.trim(), starredOnly)

    suspend fun insert(recording: RecordingEntity): Long = withContext(Dispatchers.IO) {
        dao.insert(recording)
    }

    suspend fun rename(recording: RecordingEntity, newTitle: String) = withContext(Dispatchers.IO) {
        val sanitizedBase = newTitle
            .trim()
            .removeSuffix(".${recording.extension}")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
        if (sanitizedBase.isEmpty()) return@withContext

        val newDisplayNameWithExt = "$sanitizedBase.${recording.extension}"
        runCatching {
            val uri = Uri.parse(recording.mediaStoreUri)
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, newDisplayNameWithExt)
                put(MediaStore.Audio.Media.TITLE, sanitizedBase)
            }
            context.contentResolver.update(uri, values, null, null)
        }
        dao.renameRecording(recording.id, newDisplayNameWithExt, sanitizedBase)
    }

    suspend fun toggleStar(recording: RecordingEntity) = withContext(Dispatchers.IO) {
        dao.updateStarred(recording.id, !recording.isStarred)
    }

    suspend fun delete(recording: RecordingEntity) = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(recording.mediaStoreUri)
            context.contentResolver.delete(uri, null, null)
        }
        dao.deleteRecording(recording.id)
    }
}
