package `in`.satishyadav.dhvani.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "recordings")
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val displayNameWithExt: String,
    val baseName: String,
    val extension: String,
    val mimeType: String,
    val mediaStoreUri: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val formatLabel: String,
    val sampleRate: Int,
    val bitrateKbps: Int,
    val noiseCancellationUsed: Boolean,
    val createdAt: Long,
    val isStarred: Boolean = false,
    val waveformPeaks: String = ""
)
