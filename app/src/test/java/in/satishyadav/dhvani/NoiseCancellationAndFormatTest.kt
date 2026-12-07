package `in`.satishyadav.dhvani

import `in`.satishyadav.dhvani.audio.NoiseCancellationManager
import `in`.satishyadav.dhvani.data.preferences.AdvanceAudioFormat
import `in`.satishyadav.dhvani.data.preferences.RecorderSettings
import `in`.satishyadav.dhvani.data.preferences.RecordingPipelineMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class NoiseCancellationAndFormatTest {

    @Test
    fun basicModeEnforcesOpusOggExclusively() {
        val settings = RecorderSettings(
            pipelineMode = RecordingPipelineMode.BASIC,
            advanceFormat = AdvanceAudioFormat.MP3
        )
        assertEquals("ogg", settings.activeExtension)
        assertEquals(48000, settings.activeSampleRate)
        assertEquals(64000, settings.activeBitrateBps)
        assertEquals("OPUS • 64 kbps", settings.activeFormatLabel)
    }

    @Test
    fun advanceModeSupportsAllFiveFormats() {
        val formats = AdvanceAudioFormat.entries
        assertEquals(5, formats.size)

        val expectedExtensions = mapOf(
            AdvanceAudioFormat.OPUS to "ogg",
            AdvanceAudioFormat.AAC to "m4a",
            AdvanceAudioFormat.MP3 to "mp3",
            AdvanceAudioFormat.AMR_WB to "awb",
            AdvanceAudioFormat.OPUS_LITE to "ogg"
        )

        formats.forEach { format ->
            val settings = RecorderSettings(
                pipelineMode = RecordingPipelineMode.ADVANCE,
                advanceFormat = format
            )
            assertEquals(expectedExtensions[format], settings.activeExtension)
            assertEquals(format.sampleRate, settings.activeSampleRate)
            assertEquals(format.bitrateBps, settings.activeBitrateBps)
            assertEquals(format.formatLabel, settings.activeFormatLabel)
        }
    }

    @Test
    fun noiseCancellationManagerFallsBackToSpectralGateWhenHardwareNsUnavailable() {
        val manager = NoiseCancellationManager(
            sampleRate = 48000,
            isHardwareNsAvailable = { false },
            isHardwareAecAvailable = { false },
            isHardwareAgcAvailable = { false }
        )

        val state = manager.resolveSessionState(
            noiseCancellationEnabled = true,
            autoGainControlEnabled = true
        )

        assertTrue(state.noiseCancellationRequested)
        assertFalse(state.hardwareNoiseSuppressorActive)
        assertTrue(state.spectralGateFallbackActive)
        assertFalse(state.agcActive)

        // Feed low-level constant background noise into spectral gate fallback
        // and verify it attenuates quiet noise frames cleanly without overflowing.
        val quietNoise = ShortArray(1024) { idx ->
            if (idx % 2 == 0) 40 else -40
        }
        repeat(6) {
            val copy = quietNoise.clone()
            manager.processPcmIfNeeded(copy, copy.size)
            val maxSample = copy.maxOf { abs(it.toInt()) }
            assertTrue("Expected attenuated or bounded noise, got $maxSample", maxSample <= 45)
        }
        manager.release()
    }

    @Test
    fun noiseCancellationManagerUsesHardwareNsWhenAvailable() {
        val manager = NoiseCancellationManager(
            sampleRate = 48000,
            isHardwareNsAvailable = { true },
            isHardwareAecAvailable = { true },
            isHardwareAgcAvailable = { true }
        )

        val state = manager.resolveSessionState(
            noiseCancellationEnabled = true,
            autoGainControlEnabled = true
        )

        assertTrue(state.hardwareNoiseSuppressorActive)
        assertTrue(state.hardwareAecActive)
        assertFalse(state.spectralGateFallbackActive)
        assertTrue(state.agcActive)
        manager.release()
    }
}
