package `in`.satishyadav.dhvani

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import `in`.satishyadav.dhvani.data.db.DhvaniDatabase
import `in`.satishyadav.dhvani.data.db.RecordingDao
import `in`.satishyadav.dhvani.data.db.RecordingEntity
import `in`.satishyadav.dhvani.data.repository.RecordingRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecordingDaoAndRenameTest {

    private lateinit var database: DhvaniDatabase
    private lateinit var dao: RecordingDao
    private lateinit var repository: RecordingRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, DhvaniDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.recordingDao()
        repository = RecordingRepository(context, dao)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun insertRenamePreservingExtensionAndDeleteRecording() = runTest {
        val initial = RecordingEntity(
            displayNameWithExt = "20261207_REC001.ogg",
            baseName = "20261207_REC001",
            extension = "ogg",
            mimeType = "audio/ogg",
            mediaStoreUri = "content://media/external/audio/media/42",
            durationMs = 15_000L,
            sizeBytes = 120_000L,
            formatLabel = "OPUS • 64 kbps",
            sampleRate = 48_000,
            bitrateKbps = 64,
            noiseCancellationUsed = false,
            createdAt = 1_796_600_000_000L
        )

        val insertedId = repository.insert(initial)
        assertTrue(insertedId > 0L)

        val afterInsert = dao.observeAllRecordings().first()
        assertEquals(1, afterInsert.size)
        assertEquals("20261207_REC001.ogg", afterInsert.first().displayNameWithExt)

        // Rename base name without typing extension -> preserves ".ogg"
        repository.rename(afterInsert.first(), "Client_Meeting")

        val afterRename = dao.getById(insertedId)!!
        assertEquals("Client_Meeting", afterRename.baseName)
        assertEquals("Client_Meeting.ogg", afterRename.displayNameWithExt)
        assertEquals("ogg", afterRename.extension)

        // Delete recording -> removed from Room
        repository.delete(afterRename)
        assertNull(dao.getById(insertedId))
        assertTrue(dao.observeAllRecordings().first().isEmpty())
    }
}
