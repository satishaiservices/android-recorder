package `in`.satishyadav.dhvani.audio

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MicrophoneInfo
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor

data class NoiseCancellationSessionState(
    val noiseCancellationRequested: Boolean,
    val hardwareNoiseSuppressorActive: Boolean,
    val hardwareAecActive: Boolean,
    val spectralGateFallbackActive: Boolean,
    val agcActive: Boolean
)

/**
 * Coordinates multi-mic beamforming selection, hardware NoiseSuppressor + AcousticEchoCanceler,
 * AutomaticGainControl, and automatic software [SpectralNoiseGate] fallback when hardware
 * NoiseSuppressor is unavailable on the device.
 */
class NoiseCancellationManager(
    private val sampleRate: Int,
    private val isHardwareNsAvailable: () -> Boolean = { NoiseSuppressor.isAvailable() },
    private val isHardwareAecAvailable: () -> Boolean = { AcousticEchoCanceler.isAvailable() },
    private val isHardwareAgcAvailable: () -> Boolean = { AutomaticGainControl.isAvailable() }
) {
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var agc: AutomaticGainControl? = null
    private var spectralGate: SpectralNoiseGate? = null

    fun resolveSessionState(
        noiseCancellationEnabled: Boolean,
        autoGainControlEnabled: Boolean
    ): NoiseCancellationSessionState {
        val hwNs = noiseCancellationEnabled && isHardwareNsAvailable()
        val hwAec = noiseCancellationEnabled && isHardwareAecAvailable()
        val fallback = noiseCancellationEnabled && !hwNs
        val agcOn = autoGainControlEnabled && isHardwareAgcAvailable()

        spectralGate = if (fallback) SpectralNoiseGate(sampleRate) else null

        return NoiseCancellationSessionState(
            noiseCancellationRequested = noiseCancellationEnabled,
            hardwareNoiseSuppressorActive = hwNs,
            hardwareAecActive = hwAec,
            spectralGateFallbackActive = fallback,
            agcActive = agcOn
        )
    }

    fun attachToAudioRecord(
        audioRecord: AudioRecord,
        audioManager: AudioManager,
        noiseCancellationEnabled: Boolean,
        autoGainControlEnabled: Boolean
    ): NoiseCancellationSessionState {
        if (noiseCancellationEnabled) {
            selectPreferredPrimaryOrBeamformingMic(audioManager)?.let { preferredDevice ->
                audioRecord.preferredDevice = preferredDevice
            }
        }

        val sessionId = audioRecord.audioSessionId
        var nsAttached = false
        var aecAttached = false
        var agcAttached = false

        if (noiseCancellationEnabled && isHardwareNsAvailable()) {
            noiseSuppressor = runCatching {
                NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
            nsAttached = noiseSuppressor != null
        }

        if (noiseCancellationEnabled && isHardwareAecAvailable()) {
            echoCanceler = runCatching {
                AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
            aecAttached = echoCanceler != null
        }

        if (autoGainControlEnabled && isHardwareAgcAvailable()) {
            agc = runCatching {
                AutomaticGainControl.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
            agcAttached = agc != null
        }

        val useFallback = noiseCancellationEnabled && !nsAttached
        spectralGate = if (useFallback) SpectralNoiseGate(sampleRate) else null

        return NoiseCancellationSessionState(
            noiseCancellationRequested = noiseCancellationEnabled,
            hardwareNoiseSuppressorActive = nsAttached,
            hardwareAecActive = aecAttached,
            spectralGateFallbackActive = useFallback,
            agcActive = agcAttached
        )
    }

    fun processPcmIfNeeded(pcm: ShortArray, sampleCount: Int) {
        spectralGate?.processInPlace(pcm, sampleCount)
    }

    fun release() {
        runCatching { noiseSuppressor?.release() }
        runCatching { echoCanceler?.release() }
        runCatching { agc?.release() }
        noiseSuppressor = null
        echoCanceler = null
        agc = null
        spectralGate = null
    }

    fun selectPreferredPrimaryOrBeamformingMic(audioManager: AudioManager): AudioDeviceInfo? {
        val microphones = runCatching { audioManager.microphones }.getOrNull().orEmpty()
        val preferredMicInfo = microphones.firstOrNull { mic ->
            mic.type == AudioDeviceInfo.TYPE_BUILTIN_MIC &&
                (mic.directionality != MicrophoneInfo.DIRECTIONALITY_UNKNOWN ||
                    mic.location == MicrophoneInfo.LOCATION_MAINBODY)
        } ?: microphones.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }

        val inputDevices = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        return if (preferredMicInfo != null) {
            inputDevices.firstOrNull { device ->
                device.type == AudioDeviceInfo.TYPE_BUILTIN_MIC &&
                    device.id == preferredMicInfo.id
            } ?: inputDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        } else {
            inputDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        }
    }
}
