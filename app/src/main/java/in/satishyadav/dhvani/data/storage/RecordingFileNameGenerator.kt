package `in`.satishyadav.dhvani.data.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import `in`.satishyadav.dhvani.data.db.RecordingDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class GeneratedRecordingName(
    val datePrefix: String,
    val counter: Int,
    val baseName: String,
    val extension: String,
    val displayNameWithExt: String
)

data class MediaStoreCommitResult(
    val uri: Uri,
    val sizeBytes: Long,
    val generatedName: GeneratedRecordingName
)

/**
 * Generates collision-free sequential recording filenames using the pattern:
 * "YYYYMMDD_REC0xx.<ext>" (e.g. 20261207_REC001.ogg, 20261207_REC002.mp3)
 * by scanning both Room and MediaStore, and commits finished recordings
 * atomically into the public "Music/Dhvani/" directory.
 */
class RecordingFileNameGenerator(
    private val context: Context,
    private val recordingDao: RecordingDao
) {
    suspend fun generateNextName(
        extension: String,
        date: LocalDate = LocalDate.now()
    ): GeneratedRecordingName = withContext(Dispatchers.IO) {
        val normalizedExt = extension.trimStart('.').lowercase(Locale.US)
        val datePrefix = date.format(DateTimeFormatter.BASIC_ISO_DATE)
        val counterPattern = Regex(
            "^${Regex.escape(datePrefix)}_REC(\\d+)(?:\\.[^.]+)?$",
            RegexOption.IGNORE_CASE
        )

        var maxCounter = 0

        // 1. Scan Room database entries for today's date prefix
        val roomNames = recordingDao.getDisplayNamesForPrefix(datePrefix)
        for (name in roomNames) {
            val match = counterPattern.matchEntire(name.trim())
            val parsed = match?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (parsed != null && parsed > maxCounter) {
                maxCounter = parsed
            }
        }

        // 2. Scan MediaStore public audio entries for today's date prefix
        val resolver = context.contentResolver
        val projection = arrayOf(MediaStore.Audio.Media.DISPLAY_NAME)
        val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("${datePrefix}_REC%")

        runCatching {
            resolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                if (nameCol >= 0) {
                    while (cursor.moveToNext()) {
                        val displayName = cursor.getString(nameCol) ?: continue
                        val match = counterPattern.matchEntire(displayName.trim())
                        val parsed = match?.groupValues?.getOrNull(1)?.toIntOrNull()
                        if (parsed != null && parsed > maxCounter) {
                            maxCounter = parsed
                        }
                    }
                }
            }
        }

        val nextCounter = maxCounter + 1
        val counterStr = String.format(Locale.US, "%03d", nextCounter)
        val baseName = "${datePrefix}_REC$counterStr"
        val displayNameWithExt = "$baseName.$normalizedExt"

        GeneratedRecordingName(
            datePrefix = datePrefix,
            counter = nextCounter,
            baseName = baseName,
            extension = normalizedExt,
            displayNameWithExt = displayNameWithExt
        )
    }

    /**
     * Generates a collision-free converted filename matching
     * "<originalBaseName>_converted.<ext>" (or "<originalBaseName>_converted_2.<ext>", etc.
     * if duplicates already exist in Room or MediaStore).
     */
    suspend fun generateConvertedName(
        originalBaseName: String,
        extension: String
    ): GeneratedRecordingName = withContext(Dispatchers.IO) {
        val normalizedExt = extension.trimStart('.').lowercase(Locale.US)
        val cleanOriginal = originalBaseName
            .substringBeforeLast('.')
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifEmpty { "Dhvani_Audio" }

        val convertedRoot = "${cleanOriginal}_converted"
        val existingNames = HashSet<String>()

        recordingDao.getDisplayNamesStartingWith(convertedRoot).forEach {
            existingNames.add(it.lowercase(Locale.US))
        }

        val resolver = context.contentResolver
        val projection = arrayOf(MediaStore.Audio.Media.DISPLAY_NAME)
        val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("$convertedRoot%")
        runCatching {
            resolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                if (nameCol >= 0) {
                    while (cursor.moveToNext()) {
                        cursor.getString(nameCol)?.let { existingNames.add(it.lowercase(Locale.US)) }
                    }
                }
            }
        }

        var suffixCounter = 1
        var candidateBase = convertedRoot
        var candidateFull = "$candidateBase.$normalizedExt"
        while (existingNames.contains(candidateFull.lowercase(Locale.US))) {
            suffixCounter++
            candidateBase = "${convertedRoot}_$suffixCounter"
            candidateFull = "$candidateBase.$normalizedExt"
        }

        GeneratedRecordingName(
            datePrefix = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE),
            counter = suffixCounter,
            baseName = candidateBase,
            extension = normalizedExt,
            displayNameWithExt = candidateFull
        )
    }

    /**
     * Atomically commits [tempFile] into public "Music/Dhvani/" via MediaStore
     * using IS_PENDING = 1 -> write -> IS_PENDING = 0.
     */
    suspend fun saveTempFileToPublicMusicDhvani(
        tempFile: File,
        extension: String,
        mimeType: String,
        durationMs: Long,
        explicitGeneratedName: GeneratedRecordingName? = null
    ): MediaStoreCommitResult = withContext(Dispatchers.IO) {
        require(tempFile.exists() && tempFile.length() > 0L) {
            "Temporary recording file is missing or empty"
        }

        val generatedName = explicitGeneratedName ?: generateNextName(extension)
        val resolver = context.contentResolver
        val fileSize = tempFile.length()

        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, generatedName.displayNameWithExt)
            put(MediaStore.Audio.Media.TITLE, generatedName.baseName)
            put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/Dhvani")
            put(MediaStore.Audio.Media.DURATION, durationMs.coerceAtLeast(0L))
            put(MediaStore.Audio.Media.SIZE, fileSize)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Failed to create MediaStore entry in Music/Dhvani")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                tempFile.inputStream().use { input ->
                    input.copyTo(out, bufferSize = 32 * 1024)
                }
            } ?: error("Failed to open MediaStore output stream for $uri")

            val commitValues = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            resolver.update(uri, commitValues, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        } finally {
            runCatching {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            }
        }

        MediaStoreCommitResult(
            uri = uri,
            sizeBytes = fileSize,
            generatedName = generatedName
        )
    }
}
