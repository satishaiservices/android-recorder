package `in`.satishyadav.dhvani.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "recordings")
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val fileName: String,
    val filePath: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val sampleRate: Int,
    val bitrateKbps: Int,
    val channels: Int,
    val createdAtEpochMs: Long,
    val isStarred: Boolean = false,
    val waveformPeaks: String = ""
)
