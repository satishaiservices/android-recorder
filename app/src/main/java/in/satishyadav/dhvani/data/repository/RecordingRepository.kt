package `in`.satishyadav.dhvani.data.repository

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import `in`.satishyadav.dhvani.data.db.RecordingDao
import `in`.satishyadav.dhvani.data.db.RecordingEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class RecordingRepository(
    private val context: Context,
    private val dao: RecordingDao
) {
    fun recordingsDirectory(): File {
        val dir = File(context.filesDir, "recordings")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun observeRecordings(query: String, starredOnly: Boolean): Flow<List<RecordingEntity>> =
        dao.observeFiltered(query.trim(), starredOnly)

    suspend fun insert(recording: RecordingEntity): Long = withContext(Dispatchers.IO) {
        dao.insert(recording)
    }

    suspend fun rename(id: Long, newTitle: String) = withContext(Dispatchers.IO) {
        val cleaned = newTitle.trim()
        if (cleaned.isNotEmpty()) {
            dao.updateTitle(id, cleaned)
        }
    }

    suspend fun toggleStar(recording: RecordingEntity) = withContext(Dispatchers.IO) {
        dao.updateStarred(recording.id, !recording.isStarred)
    }

    suspend fun delete(recording: RecordingEntity) = withContext(Dispatchers.IO) {
        dao.deleteById(recording.id)
        runCatching {
            val file = File(recording.filePath)
            if (file.exists()) {
                file.delete()
            }
        }
    }

    /**
     * Exports the private MP3 recording to the public device Music/Dhvani (or Recordings/Dhvani)
     * collection via MediaStore without requiring legacy storage permissions on Android 10+.
     */
    suspend fun exportToPublicStorage(recording: RecordingEntity): Result<Uri> =
        withContext(Dispatchers.IO) {
            runCatching {
                val sourceFile = File(recording.filePath)
                require(sourceFile.exists()) { "Recording file not found" }

                val safeTitle = recording.title
                    .replace(Regex("[^A-Za-z0-9._ -]"), "_")
                    .trim()
                    .ifEmpty { "Dhvani_Recording" }
                val exportName = "$safeTitle.mp3"

                val relativeDir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    "${Environment.DIRECTORY_RECORDINGS}/Dhvani"
                } else {
                    "${Environment.DIRECTORY_MUSIC}/Dhvani"
                }

                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, exportName)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, relativeDir)
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }

                val resolver = context.contentResolver
                val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val uri = resolver.insert(collection, values)
                    ?: error("Failed to create MediaStore entry")

                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { input ->
                            input.copyTo(out)
                        }
                    } ?: error("Unable to open MediaStore output stream")

                    values.clear()
                    values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (t: Throwable) {
                    resolver.delete(uri, null, null)
                    throw t
                }
                uri
            }
        }
}
