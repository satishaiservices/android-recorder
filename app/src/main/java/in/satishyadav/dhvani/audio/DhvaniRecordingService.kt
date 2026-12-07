package `in`.satishyadav.dhvani.audio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.MicrophoneInfo
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import `in`.satishyadav.dhvani.MainActivity
import `in`.satishyadav.dhvani.R
import `in`.satishyadav.dhvani.data.db.RecordingEntity
import `in`.satishyadav.dhvani.data.preferences.AdvanceAudioFormat
import `in`.satishyadav.dhvani.data.preferences.RecorderSettings
import `in`.satishyadav.dhvani.data.preferences.RecordingPipelineMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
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
    val pipelineMode: RecordingPipelineMode = RecordingPipelineMode.BASIC,
    val formatLabel: String = "OPUS • 64 kbps",
    val extension: String = "ogg",
    val noiseCancellationActive: Boolean = false,
    val spectralGateFallbackActive: Boolean = false,
    val agcActive: Boolean = false,
    val errorMessage: String? = null
)

/**
 * Shared recording state bridge observed by Compose UI and driven by [DhvaniRecordingService].
 */
object DhvaniRecordingStateHolder {
    internal val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    internal val _amplitudes = MutableStateFlow<List<Float>>(List(48) { 0.04f })
    val amplitudes: StateFlow<List<Float>> = _amplitudes.asStateFlow()

    internal val _liveStatus = MutableStateFlow(RecordingLiveStatus())
    val liveStatus: StateFlow<RecordingLiveStatus> = _liveStatus.asStateFlow()

    internal val _lastSavedRecording = MutableStateFlow<RecordingEntity?>(null)
    val lastSavedRecording: StateFlow<RecordingEntity?> = _lastSavedRecording.asStateFlow()

    fun clearError() {
        _liveStatus.value = _liveStatus.value.copy(errorMessage = null)
    }

    fun clearLastSavedNotice() {
        _lastSavedRecording.value = null
    }
}

/**
 * Foreground microphone service managing audio focus, PARTIAL_WAKE_LOCK,
 * live elapsed/amplitude StateFlows, persistent notification actions, and
 * both Basic (MediaRecorder OGG/OPUS) and Advance (AudioRecord + DSP + multi-format) pipelines.
 */
class DhvaniRecordingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var audioManager: AudioManager
    private lateinit var powerManager: PowerManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private var activePipeline: ActivePipeline? = null
    private var activeSettings: RecorderSettings = RecorderSettings()
    private var tempFile: File? = null
    private var isPaused = false
    private var accumulatedActiveMs = 0L
    private var activeSegmentStartMs = 0L
    private var meterJob: Job? = null
    private val collectedPeaks = mutableListOf<Float>()

    // Basic Mode state
    private var basicMediaRecorder: MediaRecorder? = null

    // Advance Mode state
    @Volatile
    private var advancePaused = false
    @Volatile
    private var advanceStopping = false
    private var advanceJob: Job? = null
    private var advanceStartResult: AdvanceStartInfo? = null

    private enum class ActivePipeline {
        BASIC,
        ADVANCE
    }

    private data class AdvanceStartInfo(
        val format: AdvanceAudioFormat,
        val noiseCancellationUsed: Boolean,
        val spectralGateFallbackUsed: Boolean,
        val agcUsed: Boolean
    )

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (DhvaniRecordingStateHolder.liveStatus.value.state == RecorderState.RECORDING) {
                    pause()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        powerManager = getSystemService(PowerManager::class.java)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val settings = RecorderSettings(
                    pipelineMode = RecordingPipelineMode.fromId(intent.getStringExtra(EXTRA_PIPELINE)),
                    advanceFormat = AdvanceAudioFormat.fromId(intent.getStringExtra(EXTRA_FORMAT)),
                    noiseCancellationEnabled = intent.getBooleanExtra(EXTRA_NC, true),
                    autoGainControlEnabled = intent.getBooleanExtra(EXTRA_AGC, true)
                )
                start(settings)
            }
            ACTION_PAUSE -> pause()
            ACTION_RESUME -> resume()
            ACTION_STOP -> stop()
            ACTION_DELETE -> delete()
        }
        return START_NOT_STICKY
    }

    fun start(settings: RecorderSettings) {
        if (!hasRecordPermission()) {
            DhvaniRecordingStateHolder._liveStatus.value = RecordingLiveStatus(
                errorMessage = "Microphone permission is required to record."
            )
            stopSelf()
            return
        }
        if (DhvaniRecordingStateHolder.liveStatus.value.state != RecorderState.IDLE) {
            return
        }

        activeSettings = settings
        accumulatedActiveMs = 0L
        isPaused = false
        collectedPeaks.clear()
        DhvaniRecordingStateHolder._elapsedMs.value = 0L
        DhvaniRecordingStateHolder._amplitudes.value = List(48) { 0.04f }

        promoteToForeground("Preparing recorder…", isPaused = false)
        requestAudioFocus()
        acquireWakeLock()

        val started = when (settings.pipelineMode) {
            RecordingPipelineMode.BASIC -> startBasicPipeline()
            RecordingPipelineMode.ADVANCE -> startAdvancePipeline(settings)
        }

        if (!started) {
            releaseWakeLock()
            abandonAudioFocus()
            stopForegroundAndSelf()
        }
    }

    fun pause() {
        if (DhvaniRecordingStateHolder.liveStatus.value.state != RecorderState.RECORDING) return
        isPaused = true
        accumulatedActiveMs += (System.currentTimeMillis() - activeSegmentStartMs).coerceAtLeast(0L)
        DhvaniRecordingStateHolder._elapsedMs.value = accumulatedActiveMs

        when (activePipeline) {
            ActivePipeline.BASIC -> {
                runCatching { basicMediaRecorder?.pause() }
            }
            ActivePipeline.ADVANCE -> {
                advancePaused = true
            }
            null -> Unit
        }

        releaseWakeLock()
        DhvaniRecordingStateHolder._liveStatus.value =
            DhvaniRecordingStateHolder._liveStatus.value.copy(state = RecorderState.PAUSED)
        updateNotification("Paused • ${formatElapsed(accumulatedActiveMs)}", isPaused = true)
    }

    fun resume() {
        if (DhvaniRecordingStateHolder.liveStatus.value.state != RecorderState.PAUSED) return
        isPaused = false
        activeSegmentStartMs = System.currentTimeMillis()
        acquireWakeLock()

        when (activePipeline) {
            ActivePipeline.BASIC -> {
                runCatching { basicMediaRecorder?.resume() }
            }
            ActivePipeline.ADVANCE -> {
                advancePaused = false
            }
            null -> Unit
        }

        DhvaniRecordingStateHolder._liveStatus.value =
            DhvaniRecordingStateHolder._liveStatus.value.copy(state = RecorderState.RECORDING)
        updateNotification("Recording • ${formatElapsed(accumulatedActiveMs)}", isPaused = false)
    }

    fun stop() {
        val currentState = DhvaniRecordingStateHolder.liveStatus.value.state
        if (currentState == RecorderState.IDLE) return

        val finalDurationMs = if (!isPaused) {
            accumulatedActiveMs + (System.currentTimeMillis() - activeSegmentStartMs).coerceAtLeast(0L)
        } else {
            accumulatedActiveMs
        }

        meterJob?.cancel()
        meterJob = null

        val pipeline = activePipeline
        val fileToCommit = tempFile
        val settingsSnapshot = activeSettings
        val advanceInfo = advanceStartResult

        serviceScope.launch {
            try {
                when (pipeline) {
                    ActivePipeline.BASIC -> {
                        withContext(Dispatchers.IO) {
                            runCatching { basicMediaRecorder?.stop() }
                            runCatching { basicMediaRecorder?.release() }
                            basicMediaRecorder = null
                        }
                        if (fileToCommit != null && fileToCommit.exists() && fileToCommit.length() > 0L) {
                            commitFinishedRecording(
                                file = fileToCommit,
                                extension = "ogg",
                                mimeType = "audio/ogg",
                                formatLabel = "OPUS • 64 kbps",
                                sampleRate = 48000,
                                bitrateKbps = 64,
                                noiseCancellationUsed = false,
                                durationMs = finalDurationMs.coerceAtLeast(1L)
                            )
                        }
                    }
                    ActivePipeline.ADVANCE -> {
                        advanceStopping = true
                        advancePaused = false
                        advanceJob?.join()
                        advanceJob = null

                        val fmt = advanceInfo?.format ?: settingsSnapshot.advanceFormat
                        if (fileToCommit != null && fileToCommit.exists() && fileToCommit.length() > 0L) {
                            commitFinishedRecording(
                                file = fileToCommit,
                                extension = fmt.extension,
                                mimeType = fmt.mimeType,
                                formatLabel = fmt.formatLabel,
                                sampleRate = fmt.sampleRate,
                                bitrateKbps = fmt.bitrateBps / 1000,
                                noiseCancellationUsed = advanceInfo?.noiseCancellationUsed ?: false,
                                durationMs = finalDurationMs.coerceAtLeast(1L)
                            )
                        }
                    }
                    null -> Unit
                }
            } catch (t: Throwable) {
                runCatching { fileToCommit?.delete() }
                DhvaniRecordingStateHolder._liveStatus.value = RecordingLiveStatus(
                    errorMessage = "Save failed: ${t.message ?: "Unknown error"}"
                )
            } finally {
                resetSessionState()
                stopForegroundAndSelf()
            }
        }
    }

    /**
     * Aborts the active recording and deletes the temporary buffer file completely.
     */
    fun delete() {
        meterJob?.cancel()
        meterJob = null

        val pipeline = activePipeline
        val fileToAbort = tempFile

        serviceScope.launch {
            withContext(Dispatchers.IO) {
                when (pipeline) {
                    ActivePipeline.BASIC -> {
                        runCatching { basicMediaRecorder?.stop() }
                        runCatching { basicMediaRecorder?.reset() }
                        runCatching { basicMediaRecorder?.release() }
                        basicMediaRecorder = null
                    }
                    ActivePipeline.ADVANCE -> {
                        advanceStopping = true
                        advancePaused = false
                        advanceJob?.join()
                        advanceJob = null
                    }
                    null -> Unit
                }
                runCatching {
                    if (fileToAbort != null && fileToAbort.exists()) {
                        fileToAbort.delete()
                    }
                }
            }
            resetSessionState()
            stopForegroundAndSelf()
        }
    }

    // -------------------------------------------------------------------------
    // Basic Mode Pipeline (Hardware MediaRecorder: MIC + OGG + OPUS 48kHz/64kbps)
    // -------------------------------------------------------------------------
    private fun startBasicPipeline(): Boolean {
        return try {
            val outFile = File(cacheDir, "dhvani_basic_${System.currentTimeMillis()}.ogg")
            tempFile = outFile
            activePipeline = ActivePipeline.BASIC

            val recorder = createMediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.OGG)
                setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
                setAudioSamplingRate(48000)
                setAudioEncodingBitRate(64000)
                setAudioChannels(1)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            basicMediaRecorder = recorder
            activeSegmentStartMs = System.currentTimeMillis()

            DhvaniRecordingStateHolder._liveStatus.value = RecordingLiveStatus(
                state = RecorderState.RECORDING,
                pipelineMode = RecordingPipelineMode.BASIC,
                formatLabel = "OPUS • 64 kbps",
                extension = "ogg",
                noiseCancellationActive = false,
                spectralGateFallbackActive = false,
                agcActive = false
            )
            startBasicMeterLoop(recorder)
            true
        } catch (t: Throwable) {
            runCatching { basicMediaRecorder?.release() }
            basicMediaRecorder = null
            runCatching { tempFile?.delete() }
            tempFile = null
            DhvaniRecordingStateHolder._liveStatus.value = RecordingLiveStatus(
                errorMessage = "Basic recorder failed: ${t.message ?: "Unsupported device codec"}"
            )
            false
        }
    }

    private fun startBasicMeterLoop(recorder: MediaRecorder) {
        meterJob?.cancel()
        val liveBars = ArrayDeque<Float>(48)
        repeat(48) { liveBars.addLast(0.04f) }

        meterJob = serviceScope.launch {
            while (isActive) {
                if (!isPaused) {
                    val elapsed = accumulatedActiveMs +
                        (System.currentTimeMillis() - activeSegmentStartMs).coerceAtLeast(0L)
                    DhvaniRecordingStateHolder._elapsedMs.value = elapsed

                    val maxAmp = runCatching { recorder.maxAmplitude }.getOrDefault(0)
                    val normalized = min(1f, max(0.04f, (maxAmp / 32767f) * 1.6f))
                    collectedPeaks.add(normalized)
                    liveBars.removeFirst()
                    liveBars.addLast(normalized)
                    DhvaniRecordingStateHolder._amplitudes.value = liveBars.toList()

                    if ((elapsed / 500L) != ((elapsed - 50L) / 500L)) {
                        updateNotification("Recording OGG • ${formatElapsed(elapsed)}", isPaused = false)
                    }
                }
                delay(50L)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(this)
        } else {
            MediaRecorder()
        }
    }

    // -------------------------------------------------------------------------
    // Advance Mode Pipeline (AudioRecord 16-bit PCM + DSP + Streaming Encoder)
    // -------------------------------------------------------------------------
    @SuppressLint("MissingPermission")
    private fun startAdvancePipeline(settings: RecorderSettings): Boolean {
        val format = settings.advanceFormat
        val outFile = File(cacheDir, "dhvani_adv_${System.currentTimeMillis()}.${format.extension}")
        tempFile = outFile
        activePipeline = ActivePipeline.ADVANCE
        advancePaused = false
        advanceStopping = false

        val useNc = settings.noiseCancellationEnabled
        val useAgc = settings.autoGainControlEnabled
        val hardwareNsAvailable = NoiseSuppressor.isAvailable()
        val spectralFallbackUsed = useNc && !hardwareNsAvailable

        advanceStartResult = AdvanceStartInfo(
            format = format,
            noiseCancellationUsed = useNc,
            spectralGateFallbackUsed = spectralFallbackUsed,
            agcUsed = useAgc && AutomaticGainControl.isAvailable()
        )

        activeSegmentStartMs = System.currentTimeMillis()
        DhvaniRecordingStateHolder._liveStatus.value = RecordingLiveStatus(
            state = RecorderState.RECORDING,
            pipelineMode = RecordingPipelineMode.ADVANCE,
            formatLabel = format.formatLabel,
            extension = format.extension,
            noiseCancellationActive = useNc,
            spectralGateFallbackActive = spectralFallbackUsed,
            agcActive = useAgc && AutomaticGainControl.isAvailable()
        )

        advanceJob = serviceScope.launch(Dispatchers.IO) {
            runAdvanceAudioLoop(outFile, format, useNc, useAgc)
        }
        return true
    }

    @SuppressLint("MissingPermission")
    private suspend fun runAdvanceAudioLoop(
        outFile: File,
        format: AdvanceAudioFormat,
        useNoiseCancellation: Boolean,
        useAgc: Boolean
    ) {
        val sampleRate = format.sampleRate
        val minBufBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val pcmShortsCount = (minBufBytes / 2).coerceAtLeast(1024)
        val pcmBuffer = ShortArray(pcmShortsCount)

        val audioSource = if (useNoiseCancellation) {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        } else {
            MediaRecorder.AudioSource.MIC
        }

        var audioRecord: AudioRecord? = null
        var noiseSuppressor: NoiseSuppressor? = null
        var echoCanceler: AcousticEchoCanceler? = null
        var agc: AutomaticGainControl? = null
        var encoder: StreamingAudioEncoder? = null

        val liveBars = ArrayDeque<Float>(48)
        repeat(48) { liveBars.addLast(0.04f) }

        try {
            val recordFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()

            audioRecord = AudioRecord.Builder()
                .setAudioSource(audioSource)
                .setAudioFormat(recordFormat)
                .setBufferSizeInBytes(minBufBytes * 2)
                .build()

            if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException("AudioRecord failed to initialize for $sampleRate Hz")
            }

            if (useNoiseCancellation) {
                selectPreferredPrimaryOrBeamformingMic()?.let { preferredDevice ->
                    audioRecord.preferredDevice = preferredDevice
                }
                val sessionId = audioRecord.audioSessionId
                if (NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = runCatching {
                        NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                    }.getOrNull()
                }
                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = runCatching {
                        AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                    }.getOrNull()
                }
            }

            if (useAgc && AutomaticGainControl.isAvailable()) {
                agc = runCatching {
                    AutomaticGainControl.create(audioRecord.audioSessionId)?.apply { enabled = true }
                }.getOrNull()
            }

            val spectralGate = if (useNoiseCancellation && noiseSuppressor == null) {
                SpectralNoiseGate(sampleRate)
            } else {
                null
            }

            encoder = createStreamingEncoder(outFile, format)
            audioRecord.startRecording()

            var wasPaused = false
            var lastUiUpdateMs = 0L
            var lastNotificationSec = -1L

            while (isActive && !advanceStopping) {
                if (advancePaused) {
                    if (!wasPaused) {
                        runCatching { audioRecord.stop() }
                        wasPaused = true
                    }
                    delay(50L)
                    continue
                } else if (wasPaused) {
                    runCatching { audioRecord.startRecording() }
                    wasPaused = false
                }

                val readSamples = audioRecord.read(pcmBuffer, 0, pcmBuffer.size)
                if (readSamples > 0) {
                    spectralGate?.processInPlace(pcmBuffer, readSamples)
                    encoder.encodePcm(pcmBuffer, readSamples)

                    val amplitude = computeNormalizedAmplitude(pcmBuffer, readSamples)
                    collectedPeaks.add(amplitude)
                    liveBars.removeFirst()
                    liveBars.addLast(amplitude)

                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastUiUpdateMs >= 50L) {
                        lastUiUpdateMs = nowMs
                        val elapsed = accumulatedActiveMs +
                            (nowMs - activeSegmentStartMs).coerceAtLeast(0L)
                        DhvaniRecordingStateHolder._elapsedMs.value = elapsed
                        DhvaniRecordingStateHolder._amplitudes.value = liveBars.toList()

                        val sec = elapsed / 1000L
                        if (sec != lastNotificationSec) {
                            lastNotificationSec = sec
                            updateNotification(
                                "Recording ${format.displayName} • ${formatElapsed(elapsed)}",
                                isPaused = false
                            )
                        }
                    }
                } else if (readSamples < 0) {
                    delay(20L)
                }
            }

            runCatching { audioRecord.stop() }
        } catch (t: Throwable) {
            withContext(Dispatchers.Main.immediate) {
                DhvaniRecordingStateHolder._liveStatus.value = RecordingLiveStatus(
                    errorMessage = t.message ?: "Advance recording failed"
                )
            }
        } finally {
            runCatching { encoder?.finishAndClose() }
            runCatching { noiseSuppressor?.release() }
            runCatching { echoCanceler?.release() }
            runCatching { agc?.release() }
            runCatching { audioRecord?.release() }
        }
    }

    private fun createStreamingEncoder(
        outFile: File,
        format: AdvanceAudioFormat
    ): StreamingAudioEncoder = when (format) {
        AdvanceAudioFormat.OPUS -> MediaCodecMuxerEncoder(
            outputFile = outFile,
            muxerOutputFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG,
            codecMimeType = MediaFormat.MIMETYPE_AUDIO_OPUS,
            sampleRate = format.sampleRate,
            channelCount = 1,
            bitrateBps = format.bitrateBps
        )
        AdvanceAudioFormat.AAC -> MediaCodecMuxerEncoder(
            outputFile = outFile,
            muxerOutputFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
            codecMimeType = MediaFormat.MIMETYPE_AUDIO_AAC,
            sampleRate = format.sampleRate,
            channelCount = 1,
            bitrateBps = format.bitrateBps
        )
        AdvanceAudioFormat.MP3 -> LameMp3StreamingEncoder(
            outputFile = outFile,
            sampleRate = format.sampleRate,
            bitrateKbps = format.bitrateBps / 1000,
            quality = 2
        )
        AdvanceAudioFormat.AMR_WB -> AmrWbStreamingEncoder(
            outputFile = outFile,
            sampleRate = format.sampleRate,
            bitrateBps = format.bitrateBps
        )
        AdvanceAudioFormat.OPUS_LITE -> MediaCodecMuxerEncoder(
            outputFile = outFile,
            muxerOutputFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG,
            codecMimeType = MediaFormat.MIMETYPE_AUDIO_OPUS,
            sampleRate = format.sampleRate,
            channelCount = 1,
            bitrateBps = format.bitrateBps
        )
    }

    /**
     * Inspects AudioManager.getMicrophones() to identify the device's primary or beamforming
     * built-in microphone array and matches it against available input AudioDeviceInfo entries.
     */
    private fun selectPreferredPrimaryOrBeamformingMic(): AudioDeviceInfo? {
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

    // -------------------------------------------------------------------------
    // MediaStore Commit & Room Persistence
    // -------------------------------------------------------------------------
    private suspend fun commitFinishedRecording(
        file: File,
        extension: String,
        mimeType: String,
        formatLabel: String,
        sampleRate: Int,
        bitrateKbps: Int,
        noiseCancellationUsed: Boolean,
        durationMs: Long
    ) {
        val fileNameGenerator = DhvaniAppGraph.fileNameGenerator(applicationContext)
        val repository = DhvaniAppGraph.recordingRepository(applicationContext)

        val committed = fileNameGenerator.saveTempFileToPublicMusicDhvani(
            tempFile = file,
            extension = extension,
            mimeType = mimeType,
            durationMs = durationMs
        )

        val createdAt = System.currentTimeMillis()
        val peaks = downsamplePeaks(collectedPeaks, targetCount = 48)
        val entity = RecordingEntity(
            displayNameWithExt = committed.generatedName.displayNameWithExt,
            baseName = committed.generatedName.baseName,
            extension = committed.generatedName.extension,
            mimeType = mimeType,
            mediaStoreUri = committed.uri.toString(),
            durationMs = durationMs,
            sizeBytes = committed.sizeBytes,
            formatLabel = formatLabel,
            sampleRate = sampleRate,
            bitrateKbps = bitrateKbps,
            noiseCancellationUsed = noiseCancellationUsed,
            createdAt = createdAt,
            isStarred = false,
            waveformPeaks = peaks
        )
        val id = repository.insert(entity)
        DhvaniRecordingStateHolder._lastSavedRecording.value = entity.copy(id = id)
    }

    private fun resetSessionState() {
        releaseWakeLock()
        abandonAudioFocus()
        activePipeline = null
        tempFile = null
        advanceStartResult = null
        isPaused = false
        accumulatedActiveMs = 0L
        collectedPeaks.clear()
        DhvaniRecordingStateHolder._elapsedMs.value = 0L
        DhvaniRecordingStateHolder._amplitudes.value = List(48) { 0.04f }
        if (DhvaniRecordingStateHolder._liveStatus.value.errorMessage == null) {
            DhvaniRecordingStateHolder._liveStatus.value = RecordingLiveStatus()
        } else {
            DhvaniRecordingStateHolder._liveStatus.value =
                DhvaniRecordingStateHolder._liveStatus.value.copy(state = RecorderState.IDLE)
        }
    }

    // -------------------------------------------------------------------------
    // Audio Focus, WakeLock, & Notification
    // -------------------------------------------------------------------------
    private fun requestAudioFocus() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(audioFocusChangeListener)
            .build()
        audioFocusRequest = req
        audioManager.requestAudioFocus(req)
    }

    private fun abandonAudioFocus() {
        audioFocusRequest?.let { req ->
            runCatching { audioManager.abandonAudioFocusRequest(req) }
        }
        audioFocusRequest = null
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLock() {
        if (wakeLock == null) {
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "Dhvani::RecordingWakeLock"
            ).apply {
                setReferenceCounted(false)
            }
        }
        if (wakeLock?.isHeld == false) {
            // 6-hour safety timeout while keeping CPU awake during long active recordings
            wakeLock?.acquire(6 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
    }

    private fun promoteToForeground(text: String, isPaused: Boolean) {
        val notification = buildNotification(text, isPaused)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String, isPaused: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(text, isPaused))
    }

    private fun buildNotification(contentText: String, isPaused: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DhvaniRecordingService::class.java).apply { action = ACTION_PAUSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val resumeIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, DhvaniRecordingService::class.java).apply { action = ACTION_RESUME },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            3,
            Intent(this, DhvaniRecordingService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle("Dhvani Recorder")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)

        if (isPaused) {
            builder.addAction(0, "Resume", resumeIntent)
        } else {
            builder.addAction(0, "Pause", pauseIntent)
        }
        builder.addAction(0, "Stop", stopIntent)

        return builder.build()
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Audio Recording",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active recording status and controls"
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun stopForegroundAndSelf() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    private fun computeNormalizedAmplitude(pcm: ShortArray, count: Int): Float {
        if (count <= 0) return 0.04f
        var sumSq = 0.0
        var peak = 0
        for (i in 0 until count) {
            val s = pcm[i].toInt()
            val absS = abs(s)
            if (absS > peak) peak = absS
            sumSq += s.toDouble() * s.toDouble()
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
        val out = ArrayList<Int>(targetCount)
        for (i in 0 until targetCount) {
            val start = (i * step).toInt()
            val end = (((i + 1) * step).toInt()).coerceAtMost(peaks.size)
            var bucketMax = 0.04f
            for (j in start until max(start + 1, end)) {
                if (peaks[j] > bucketMax) bucketMax = peaks[j]
            }
            out.add((bucketMax * 100).toInt().coerceIn(4, 100))
        }
        return out.joinToString(",")
    }

    private fun formatElapsed(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    override fun onDestroy() {
        meterJob?.cancel()
        releaseWakeLock()
        abandonAudioFocus()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "dhvani_recording_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "in.satishyadav.dhvani.action.START"
        const val ACTION_PAUSE = "in.satishyadav.dhvani.action.PAUSE"
        const val ACTION_RESUME = "in.satishyadav.dhvani.action.RESUME"
        const val ACTION_STOP = "in.satishyadav.dhvani.action.STOP"
        const val ACTION_DELETE = "in.satishyadav.dhvani.action.DELETE"

        private const val EXTRA_PIPELINE = "extra_pipeline"
        private const val EXTRA_FORMAT = "extra_format"
        private const val EXTRA_NC = "extra_nc"
        private const val EXTRA_AGC = "extra_agc"

        fun start(context: Context, settings: RecorderSettings) {
            val intent = Intent(context, DhvaniRecordingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PIPELINE, settings.pipelineMode.id)
                putExtra(EXTRA_FORMAT, settings.advanceFormat.id)
                putExtra(EXTRA_NC, settings.noiseCancellationEnabled)
                putExtra(EXTRA_AGC, settings.autoGainControlEnabled)
            }
            context.startForegroundService(intent)
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, DhvaniRecordingService::class.java).apply {
                this.action = action
            }
            context.startService(intent)
        }
    }
}
