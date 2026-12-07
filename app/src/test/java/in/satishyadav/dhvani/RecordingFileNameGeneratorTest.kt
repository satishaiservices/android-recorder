package `in`.satishyadav.dhvani

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import `in`.satishyadav.dhvani.data.db.DhvaniDatabase
import `in`.satishyadav.dhvani.data.db.RecordingDao
import `in`.satishyadav.dhvani.data.db.RecordingEntity
import `in`.satishyadav.dhvani.data.storage.RecordingFileNameGenerator
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class RecordingFileNameGeneratorTest {

    private lateinit var database: DhvaniDatabase
    private lateinit var dao: RecordingDao
    private lateinit var generator: RecordingFileNameGenerator

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, DhvaniDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.recordingDao()
        generator = RecordingFileNameGenerator(context, dao)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun generatesSequentialNamesAndPreservesExtensionsAndResetsOnNewDate() = runTest {
        val day1 = LocalDate.of(2026, 12, 7)

        // First recording on day1 -> 001
        val first = generator.generateNextName(extension = "ogg", date = day1)
        assertEquals("20261207_REC001", first.baseName)
        assertEquals("20261207_REC001.ogg", first.displayNameWithExt)
        dao.insert(dummyEntity(first.displayNameWithExt, first.baseName, "ogg", "audio/ogg"))

        // Second recording on day1 -> 002 (.mp3)
        val second = generator.generateNextName(extension = "mp3", date = day1)
        assertEquals("20261207_REC002.mp3", second.displayNameWithExt)
        dao.insert(dummyEntity(second.displayNameWithExt, second.baseName, "mp3", "audio/mpeg"))

        // Seed counters 003..009 to verify 009 -> 010 formatting across .m4a and .awb
        for (i in 3..9) {
            val ext = if (i % 2 == 0) "m4a" else "awb"
            val name = generator.generateNextName(extension = ext, date = day1)
            assertEquals("20261207_REC00$i.$ext", name.displayNameWithExt)
            dao.insert(dummyEntity(name.displayNameWithExt, name.baseName, ext, "audio/mp4"))
        }

        val tenth = generator.generateNextName(extension = "m4a", date = day1)
        assertEquals("20261207_REC010", tenth.baseName)
        assertEquals("20261207_REC010.m4a", tenth.displayNameWithExt)

        // Extension preservation with leading dot
        val eleventhAwb = generator.generateNextName(extension = ".awb", date = day1)
        assertEquals("20261207_REC010.awb", eleventhAwb.displayNameWithExt) // 10th wasn't inserted yet

        // New local date resets counter back to 001
        val day2 = LocalDate.of(2026, 12, 8)
        val nextDayFirst = generator.generateNextName(extension = "ogg", date = day2)
        assertEquals("20261208_REC001.ogg", nextDayFirst.displayNameWithExt)
    }

    private fun dummyEntity(
        displayNameWithExt: String,
        baseName: String,
        extension: String,
        mimeType: String
    ) = RecordingEntity(
        displayNameWithExt = displayNameWithExt,
        baseName = baseName,
        extension = extension,
        mimeType = mimeType,
        mediaStoreUri = "content://media/external/audio/media/1",
        durationMs = 5_000L,
        sizeBytes = 40_000L,
        formatLabel = extension.uppercase(),
        sampleRate = 48_000,
        bitrateKbps = 64,
        noiseCancellationUsed = false,
        createdAt = 1_796_600_000_000L
    )
}
