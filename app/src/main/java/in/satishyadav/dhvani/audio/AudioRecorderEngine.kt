package `in`.satishyadav.dhvani.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import `in`.satishyadav.dhvani.data.db.RecordingEntity
import `in`.satishyadav.dhvani.data.preferences.RecorderSettings
import `in`.satishyadav.dhvani.data.repository.RecordingRepository
import `in`.satishyadav.dhvani.jni.LameEncoderJni
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class RecorderState {
    IDLE,
    RECORDING,
    PAUSED
}

data class RecordingLiveStatus(
    val state: RecorderState = RecorderState.IDLE,
    val elapsedMs: Long = 0L,
    val amplitudes: List<Float> = emptyList(),
    val currentTitle: String = "",
    val activeSettings: RecorderSettings = RecorderSettings(),
    val errorMessage: String? = null
)

/**
 * Coordinates AudioRecord PCM capture, real-time native libmp3lame encoding via [LameEncoderJni],
 * live amplitude metering, and persistence into Room.
 */
class AudioRecorderEngine(
    private val context: Context,
    private val repository: RecordingRepository
) {
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _liveStatus = MutableStateFlow(RecordingLiveStatus())
    val liveStatus: StateFlow<RecordingLiveStatus> = _liveStatus.asStateFlow()

    private val _lastSavedRecording = MutableStateFlow<RecordingEntity?>(null)
    val lastSavedRecording: StateFlow<RecordingEntity?> = _lastSavedRecording.asStateFlow()

    @Volatile
    private var isPausedFlag = false

    @Volatile
    private var isStoppingFlag = false

    private var recordJob: Job? = null
    private var currentOutputFile: File? = null
    private var currentCreatedAtMs: Long = 0L
    private var currentTitle: String = ""
    private var currentSettings: RecorderSettings = RecorderSettings()
    private val collectedPeaks = mutableListOf<Float>()

    fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun startRecording(settings: RecorderSettings): Boolean {
        if (!hasRecordPermission()) {
            _liveStatus.value = _liveStatus.value.copy(
                errorMessage = "Microphone permission is required to record audio."
            )
            return false
        }
        if (_liveStatus.value.state != RecorderState.IDLE) {
            return false
        }

        val timestamp = System.currentTimeMillis()
        val fileFormatter = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        val titleFormatter = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault())
        val stamp = fileFormatter.format(Date(timestamp))
        val fileName = "Dhvani_$stamp.mp3"
        val outFile = File(repository.recordingsDirectory(), fileName)
        val defaultTitle = "Recording ${titleFormatter.format(Date(timestamp))}"

        currentOutputFile = outFile
        currentCreatedAtMs = timestamp
        currentTitle = defaultTitle
        currentSettings = settings
        collectedPeaks.clear()
        isPausedFlag = false
        isStoppingFlag = false

        _liveStatus.value = RecordingLiveStatus(
            state = RecorderState.RECORDING,
            elapsedMs = 0L,
            amplitudes = List(48) { 0.04f },
            currentTitle = defaultTitle,
            activeSettings = settings,
            errorMessage = null
        )

        recordJob = engineScope.launch(Dispatchers.IO) {
            runEncodingLoop(outFile, settings)
        }
        return true
    }

    fun pauseRecording() {
        if (_liveStatus.value.state == RecorderState.RECORDING) {
            isPausedFlag = true
            _liveStatus.value = _liveStatus.value.copy(state = RecorderState.PAUSED)
        }
    }

    fun resumeRecording() {
        if (_liveStatus.value.state == RecorderState.PAUSED) {
            isPausedFlag = false
            _liveStatus.value = _liveStatus.value.copy(state = RecorderState.RECORDING)
        }
    }

    fun stopAndSave() {
        if (_liveStatus.value.state == RecorderState.IDLE) return
        isStoppingFlag = true
        isPausedFlag = false
    }

    fun discardRecording() {
        if (_liveStatus.value.state == RecorderState.IDLE) return
        val job = recordJob
        isStoppingFlag = true
        isPausedFlag = false
        engineScope.launch(Dispatchers.IO) {
            job?.join()
            currentOutputFile?.let { file ->
                if (file.exists()) file.delete()
            }
            currentOutputFile = null
            _liveStatus.value = RecordingLiveStatus()
        }
    }

    fun clearError() {
        _liveStatus.value = _liveStatus.value.copy(errorMessage = null)
    }

    fun clearLastSavedNotice() {
        _lastSavedRecording.value = null
    }

    @SuppressLint("MissingPermission")
    private suspend fun runEncodingLoop(outFile: File, settings: RecorderSettings) {
        val channelConfig = if (settings.channels == 2) {
            AudioFormat.CHANNEL_IN_STEREO
        } else {
            AudioFormat.CHANNEL_IN_MONO
        }
        val minBufBytes = AudioRecord.getMinBufferSize(
            settings.sampleRate,
            channelConfig,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val readShortsCount = (minBufBytes / 2).coerceAtLeast(2048)
        val pcmBuffer = ShortArray(readShortsCount)
        val maxSamplesPerRead = readShortsCount / settings.channels.coerceAtLeast(1)
        val mp3Buffer = ByteArray(7200 + (maxSamplesPerRead * 5) / 4 + 1024)

        var audioRecord: AudioRecord? = null
        var lameHandle = 0L
        var outputStream: BufferedOutputStream? = null
        var totalEncodedSamples = 0L
        val liveWaveform = ArrayDeque<Float>(48)
        repeat(48) { liveWaveform.addLast(0.04f) }

        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                settings.sampleRate,
                channelConfig,
                AudioFormat.ENCODING_PCM_16BIT,
                minBufBytes * 2
            )

            if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException("AudioRecord failed to initialize on this device.")
            }

            lameHandle = LameEncoderJni.init(
                inSampleRate = settings.sampleRate,
                numChannels = settings.channels,
                outSampleRate = settings.sampleRate,
                outBitrateKbps = settings.bitrateKbps,
                quality = settings.lameQuality
            )
            if (lameHandle == 0L) {
                throw IllegalStateException("Failed to initialize native LAME MP3 encoder.")
            }

            outputStream = BufferedOutputStream(FileOutputStream(outFile), 16 * 1024)
            audioRecord.startRecording()

            var wasPaused = false
            var lastUiEmitMs = 0L

            while (engineScope.isActive && !isStoppingFlag) {
                if (isPausedFlag) {
                    if (!wasPaused) {
                        runCatching { audioRecord.stop() }
                        wasPaused = true
                    }
                    delay(60L)
                    continue
                } else if (wasPaused) {
                    runCatching { audioRecord.startRecording() }
                    wasPaused = false
                }

                val readShorts = audioRecord.read(pcmBuffer, 0, pcmBuffer.size)
                if (readShorts > 0) {
                    val samplesPerChannel = readShorts / settings.channels
                    if (samplesPerChannel > 0) {
                        val mp3Bytes = LameEncoderJni.encodeBufferInterleaved(
                            handle = lameHandle,
                            pcm = pcmBuffer,
                            numSamples = samplesPerChannel,
                            mp3Out = mp3Buffer
                        )
                        if (mp3Bytes > 0) {
                            outputStream.write(mp3Buffer, 0, mp3Bytes)
                        }
                        totalEncodedSamples += samplesPerChannel

                        val amplitude = computeNormalizedAmplitude(pcmBuffer, readShorts)
                        collectedPeaks.add(amplitude)
                        liveWaveform.removeFirst()
                        liveWaveform.addLast(amplitude)

                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastUiEmitMs >= 50L) {
                            lastUiEmitMs = nowMs
                            val elapsedMs = (totalEncodedSamples * 1000L) / settings.sampleRate
                            _liveStatus.value = _liveStatus.value.copy(
                                elapsedMs = elapsedMs,
                                amplitudes = liveWaveform.toList()
                            )
                        }
                    }
                } else if (readShorts < 0) {
                    delay(20L)
                }
            }

            runCatching { audioRecord.stop() }

            if (lameHandle != 0L) {
                val flushed = LameEncoderJni.flush(lameHandle, mp3Buffer)
                if (flushed > 0) {
                    outputStream.write(mp3Buffer, 0, flushed)
                }
            }
            outputStream.flush()
            outputStream.close()
            outputStream = null

            val durationMs = (totalEncodedSamples * 1000L) / settings.sampleRate
            if (outFile.exists() && outFile.length() > 0L && durationMs > 0L) {
                val peaksString = downsamplePeaks(collectedPeaks, targetCount = 48)
                val entity = RecordingEntity(
                    title = currentTitle,
                    fileName = outFile.name,
                    filePath = outFile.absolutePath,
                    durationMs = durationMs,
                    fileSizeBytes = outFile.length(),
                    sampleRate = settings.sampleRate,
                    bitrateKbps = settings.bitrateKbps,
                    channels = settings.channels,
                    createdAtEpochMs = currentCreatedAtMs,
                    isStarred = false,
                    waveformPeaks = peaksString
                )
                val insertedId = repository.insert(entity)
                _lastSavedRecording.value = entity.copy(id = insertedId)
            } else if (outFile.exists()) {
                outFile.delete()
            }

            withContext(Dispatchers.Main.immediate) {
                _liveStatus.value = RecordingLiveStatus()
            }
        } catch (t: Throwable) {
            runCatching { outputStream?.close() }
            runCatching { if (outFile.exists()) outFile.delete() }
            withContext(Dispatchers.Main.immediate) {
                _liveStatus.value = RecordingLiveStatus(
                    errorMessage = t.message ?: "Audio recording error"
                )
            }
        } finally {
            if (lameHandle != 0L) {
                LameEncoderJni.close(lameHandle)
            }
            runCatching { audioRecord?.release() }
        }
    }

    private fun computeNormalizedAmplitude(pcm: ShortArray, count: Int): Float {
        if (count <= 0) return 0.04f
        var sumSq = 0.0
        var peak = 0
        for (i in 0 until count) {
            val sample = pcm[i].toInt()
            val absVal = abs(sample)
            if (absVal > peak) peak = absVal
            sumSq += sample.toDouble() * sample.toDouble()
        }
        val rms = sqrt(sumSq / count) / Short.MAX_VALUE.toDouble()
        val normPeak = peak.toDouble() / Short.MAX_VALUE.toDouble()
        val blended = (rms * 0.7 + normPeak * 0.3).toFloat()
        return min(1f, max(0.04f, blended * 2.2f))
    }

    private fun downsamplePeaks(peaks: List<Float>, targetCount: Int): String {
        if (peaks.isEmpty()) return ""
        if (peaks.size <= targetCount) {
            return peaks.joinToString(",") { (it * 100).toInt().coerceIn(4, 100).toString() }
        }
        val step = peaks.size.toFloat() / targetCount
        val result = ArrayList<Int>(targetCount)
        for (i in 0 until targetCount) {
            val start = (i * step).toInt()
            val end = (((i + 1) * step).toInt()).coerceAtMost(peaks.size)
            var bucketMax = 0.04f
            for (j in start until max(start + 1, end)) {
                if (peaks[j] > bucketMax) bucketMax = peaks[j]
            }
            result.add((bucketMax * 100).toInt().coerceIn(4, 100))
        }
        return result.joinToString(",")
    }
}
