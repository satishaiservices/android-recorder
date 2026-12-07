package `in`.satishyadav.dhvani.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RecordingDao {
    @Query("SELECT * FROM recordings ORDER BY createdAt DESC")
    fun observeAllRecordings(): Flow<List<RecordingEntity>>

    @Query(
        """
        SELECT * FROM recordings
        WHERE (:starredOnly = 0 OR isStarred = 1)
          AND (:query = '' OR displayNameWithExt LIKE '%' || :query || '%' OR formatLabel LIKE '%' || :query || '%')
        ORDER BY createdAt DESC
        """
    )
    fun observeFilteredRecordings(query: String, starredOnly: Boolean): Flow<List<RecordingEntity>>

    @Query("SELECT displayNameWithExt FROM recordings WHERE displayNameWithExt LIKE :datePrefix || '_REC%'")
    suspend fun getDisplayNamesForPrefix(datePrefix: String): List<String>

    @Query("SELECT displayNameWithExt FROM recordings WHERE displayNameWithExt LIKE :prefix || '%'")
    suspend fun getDisplayNamesStartingWith(prefix: String): List<String>

    @Query("SELECT * FROM recordings WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): RecordingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(recording: RecordingEntity): Long

    @Query("UPDATE recordings SET displayNameWithExt = :displayNameWithExt, baseName = :baseName WHERE id = :id")
    suspend fun renameRecording(id: Long, displayNameWithExt: String, baseName: String)

    @Query("UPDATE recordings SET isStarred = :isStarred WHERE id = :id")
    suspend fun updateStarred(id: Long, isStarred: Boolean)

    @Query("DELETE FROM recordings WHERE id = :id")
    suspend fun deleteRecording(id: Long)
}
