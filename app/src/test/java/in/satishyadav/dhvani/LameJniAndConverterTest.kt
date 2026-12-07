package `in`.satishyadav.dhvani

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import `in`.satishyadav.dhvani.audio.ConverterTargetFormat
import `in`.satishyadav.dhvani.audio.LameMp3StreamingEncoder
import `in`.satishyadav.dhvani.audio.WavStreamingEncoder
import `in`.satishyadav.dhvani.data.db.DhvaniDatabase
import `in`.satishyadav.dhvani.data.db.RecordingDao
import `in`.satishyadav.dhvani.data.db.RecordingEntity
import `in`.satishyadav.dhvani.data.storage.RecordingFileNameGenerator
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class LameJniAndConverterTest {

    private lateinit var context: Context
    private lateinit var database: DhvaniDatabase
    private lateinit var dao: RecordingDao
    private lateinit var generator: RecordingFileNameGenerator

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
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
    fun lameBufferSizingMeetsWorstCaseMp3FrameOutputBounds() {
        // Standard 1024-sample PCM frame
        val samples1024 = 1024
        val bufSize1024 = LameMp3StreamingEncoder.computeRequiredMp3BufferSize(samples1024)
        // LAME specification requires at least 1.25 * num_samples + 7200 bytes
        val lameMinimum = (1.25 * samples1024).toInt() + 7200
        assertTrue(bufSize1024 >= lameMinimum)

        // Zero-sample flush headroom must still exceed LAME's 7200-byte flush bound
        val flushBufSize = LameMp3StreamingEncoder.computeRequiredMp3BufferSize(0)
        assertTrue(flushBufSize >= 7200)

        // Larger 44.1 kHz frame chunk
        val samples44k = 44100
        val bufSize44k = LameMp3StreamingEncoder.computeRequiredMp3BufferSize(samples44k)
        assertTrue(bufSize44k >= (1.25 * samples44k).toInt() + 7200)
    }

    @Test
    fun converterTargetFormatsCoverAllFiveOutputs() {
        assertEquals(
            setOf("ogg", "m4a", "mp3", "wav", "awb"),
            ConverterTargetFormat.entries.map { it.extension }.toSet()
        )
        assertEquals(16000, ConverterTargetFormat.AMR_WB.targetSampleRate)
        assertEquals(23850, ConverterTargetFormat.AMR_WB.bitrateBps)
    }

    @Test
    fun wavStreamingEncoderWritesValidRiffHeaderAndDataSizes() {
        val tempWav = File(context.cacheDir, "test_wav_encoder.wav")
        if (tempWav.exists()) tempWav.delete()

        try {
            val encoder = WavStreamingEncoder(
                outputFile = tempWav,
                sampleRate = 44100,
                channels = 2
            )
            val pcm = ShortArray(200) { (it * 100).toShort() }
            encoder.encodePcm(pcm, pcm.size)
            encoder.finishAndClose()

            val bytes = tempWav.readBytes()
            val expectedDataBytes = 200 * 2
            assertEquals(44 + expectedDataBytes, bytes.size)

            val header = ByteBuffer.wrap(bytes, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
            val riff = ByteArray(4).also { header.get(it) }
            val chunkSize = header.int
            val wave = ByteArray(4).also { header.get(it) }
            val fmt = ByteArray(4).also { header.get(it) }
            val subchunk1Size = header.int
            val audioFormat = header.short.toInt()
            val channels = header.short.toInt()
            val sampleRate = header.int
            header.int // byteRate
            header.short // blockAlign
            val bitsPerSample = header.short.toInt()
            val data = ByteArray(4).also { header.get(it) }
            val subchunk2Size = header.int

            assertEquals("RIFF", String(riff, Charsets.US_ASCII))
            assertEquals(36 + expectedDataBytes, chunkSize)
            assertEquals("WAVE", String(wave, Charsets.US_ASCII))
            assertEquals("fmt ", String(fmt, Charsets.US_ASCII))
            assertEquals(16, subchunk1Size)
            assertEquals(1, audioFormat)
            assertEquals(2, channels)
            assertEquals(44100, sampleRate)
            assertEquals(16, bitsPerSample)
            assertEquals("data", String(data, Charsets.US_ASCII))
            assertEquals(expectedDataBytes, subchunk2Size)
        } finally {
            tempWav.delete()
        }
    }

    @Test
    fun convertedFileNamesAppendConvertedSuffixAndAutoNumberDuplicates() = runTest {
        val first = generator.generateConvertedName(
            originalBaseName = "Interview_Clip.wav",
            extension = "mp3"
        )
        assertEquals("Interview_Clip_converted", first.baseName)
        assertEquals("Interview_Clip_converted.mp3", first.displayNameWithExt)

        dao.insert(
            RecordingEntity(
                displayNameWithExt = first.displayNameWithExt,
                baseName = first.baseName,
                extension = "mp3",
                mimeType = "audio/mpeg",
                mediaStoreUri = "content://media/external/audio/media/99",
                durationMs = 12_000L,
                sizeBytes = 192_000L,
                formatLabel = "MP3 • 128 kbps",
                sampleRate = 44_100,
                bitrateKbps = 128,
                noiseCancellationUsed = false,
                createdAt = 1_796_600_100_000L
            )
        )

        val second = generator.generateConvertedName(
            originalBaseName = "Interview_Clip",
            extension = "mp3"
        )
        assertEquals("Interview_Clip_converted_2", second.baseName)
        assertEquals("Interview_Clip_converted_2.mp3", second.displayNameWithExt)
    }
}
