package `in`.satishyadav.dhvani.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.OpenableColumns
import `in`.satishyadav.dhvani.data.db.RecordingEntity
import `in`.satishyadav.dhvani.data.repository.RecordingRepository
import `in`.satishyadav.dhvani.data.storage.RecordingFileNameGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

enum class ConverterTargetFormat(
    val id: String,
    val displayName: String,
    val extension: String,
    val mimeType: String,
    val targetSampleRate: Int,
    val bitrateBps: Int,
    val formatLabel: String,
    val subtitle: String
) {
    OPUS(
        id = "opus",
        displayName = "OPUS",
        extension = "ogg",
        mimeType = "audio/ogg",
        targetSampleRate = 48000,
        bitrateBps = 64000,
        formatLabel = "OPUS • 64 kbps",
        subtitle = "48 kHz • 64 kbps • Compact OGG"
    ),
    AAC(
        id = "aac",
        displayName = "AAC",
        extension = "m4a",
        mimeType = "audio/mp4",
        targetSampleRate = 44100,
        bitrateBps = 128000,
        formatLabel = "AAC • 128 kbps",
        subtitle = "44.1 kHz • 128 kbps • MPEG-4 M4A"
    ),
    MP3(
        id = "mp3",
        displayName = "MP3",
        extension = "mp3",
        mimeType = "audio/mpeg",
        targetSampleRate = 44100,
        bitrateBps = 128000,
        formatLabel = "MP3 • 128 kbps",
        subtitle = "44.1 kHz • 128 kbps • Native LAME"
    ),
    WAV(
        id = "wav",
        displayName = "WAV",
        extension = "wav",
        mimeType = "audio/wav",
        targetSampleRate = 0, // Preserves input sample rate
        bitrateBps = 0,
        formatLabel = "WAV • 16-bit PCM",
        subtitle = "Uncompressed RIFF PCM"
    ),
    AMR_WB(
        id = "amr_wb",
        displayName = "AMR-WB",
        extension = "awb",
        mimeType = "audio/amr-wb",
        targetSampleRate = 16000,
        bitrateBps = 23850,
        formatLabel = "AMR-WB • 23.85 kbps",
        subtitle = "16 kHz Mono • Ultra-compact voice"
    )
}

sealed interface ConversionStatus {
    data object Idle : ConversionStatus
    data class Converting(
        val sourceName: String,
        val targetFormat: ConverterTargetFormat,
        val progress: Float
    ) : ConversionStatus
    data class Success(val recording: RecordingEntity) : ConversionStatus
    data class Error(val message: String) : ConversionStatus
}

/**
 * Offline storage audio format converter powered by Android MediaExtractor + MediaCodec
 * decoding to 16-bit PCM with automatic channel mapping and sample-rate resampling,
 * streaming directly into OPUS, AAC, MP3 (LAME), WAV, or AMR-WB inside "Music/Dhvani/".
 */
class AudioConverterEngine(
    private val context: Context,
    private val fileNameGenerator: RecordingFileNameGenerator,
    private val recordingRepository: RecordingRepository
) {
    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _status = MutableStateFlow<ConversionStatus>(ConversionStatus.Idle)
    val status: StateFlow<ConversionStatus> = _status.asStateFlow()

    fun resetStatus() {
        _progress.value = 0f
        _status.value = ConversionStatus.Idle
    }

    suspend fun convertAudioUri(
        sourceUri: Uri,
        targetFormat: ConverterTargetFormat
    ): Result<RecordingEntity> = withContext(Dispatchers.IO) {
        val originalDisplayName = resolveDisplayName(sourceUri)
        val originalBaseName = originalDisplayName.substringBeforeLast('.').ifBlank { "Dhvani_Audio" }

        _progress.value = 0f
        _status.value = ConversionStatus.Converting(originalDisplayName, targetFormat, 0f)

        val tempOutFile = File(
            context.cacheDir,
            "dhvani_conv_${System.currentTimeMillis()}.${targetFormat.extension}"
        )

        var extractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: StreamingAudioEncoder? = null

        try {
            extractor = MediaExtractor().apply {
                setDataSource(context, sourceUri, null)
            }

            val audioTrackIndex = (0 until extractor.trackCount).firstOrNull { idx ->
                val fmt = extractor.getTrackFormat(idx)
                fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("Selected file contains no supported audio track")

            extractor.selectTrack(audioTrackIndex)
            val inputFormat = extractor.getTrackFormat(audioTrackIndex)
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: error("Unknown audio MIME type")

            var inSampleRate = inputFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44100)
            var inChannels = inputFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 1)
            var pcmEncoding = inputFormat.getIntegerOrDefault(
                MediaFormat.KEY_PCM_ENCODING,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L)
            } else {
                0L
            }

            decoder = MediaCodec.createDecoderByType(inputMime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            val outChannels = when (targetFormat) {
                ConverterTargetFormat.AMR_WB -> 1
                else -> inChannels.coerceIn(1, 2)
            }
            val outSampleRate = if (targetFormat.targetSampleRate > 0) {
                targetFormat.targetSampleRate
            } else {
                inSampleRate
            }

            var resampler = PcmChannelAndRateAdapter(
                inSampleRate = inSampleRate,
                inChannels = inChannels,
                outSampleRate = outSampleRate,
                outChannels = outChannels
            )
            encoder = createTargetEncoder(tempOutFile, targetFormat, outSampleRate, outChannels)

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var totalOutFrames = 0L
            val collectedPeaks = mutableListOf<Float>()

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val sampleTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, sampleTimeUs, 0)
                                extractor.advance()

                                if (durationUs > 0L) {
                                    val p = (sampleTimeUs.toFloat() / durationUs.toFloat())
                                        .coerceIn(0f, 0.94f)
                                    updateProgress(originalDisplayName, targetFormat, p)
                                }
                            }
                        }
                    }
                }

                val outIdx = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val newFmt = decoder.outputFormat
                        inSampleRate = newFmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, inSampleRate)
                        inChannels = newFmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, inChannels)
                        pcmEncoding = newFmt.getIntegerOrDefault(
                            MediaFormat.KEY_PCM_ENCODING,
                            AudioFormat.ENCODING_PCM_16BIT
                        )
                        val resolvedOutRate = if (targetFormat.targetSampleRate > 0) {
                            targetFormat.targetSampleRate
                        } else {
                            inSampleRate
                        }
                        resampler = PcmChannelAndRateAdapter(
                            inSampleRate = inSampleRate,
                            inChannels = inChannels,
                            outSampleRate = resolvedOutRate,
                            outChannels = outChannels
                        )
                    }
                    outIdx >= 0 -> {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)

                            val decodedShorts = extractPcm16(outBuf, bufferInfo.size, pcmEncoding)
                            val adapted = resampler.adapt(decodedShorts)
                            if (adapted.isNotEmpty()) {
                                encoder.encodePcm(adapted, adapted.size)
                                totalOutFrames += (adapted.size / outChannels)
                                collectedPeaks.add(computeChunkPeak(adapted))
                            }
                        }
                        val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) {
                            outputDone = true
                        }
                    }
                }
            }

            encoder.finishAndClose()
            encoder = null

            updateProgress(originalDisplayName, targetFormat, 0.96f)

            val computedDurationMs = if (totalOutFrames > 0L) {
                (totalOutFrames * 1000L) / outSampleRate.coerceAtLeast(8000)
            } else {
                (durationUs / 1000L).coerceAtLeast(1L)
            }

            val convertedName = fileNameGenerator.generateConvertedName(
                originalBaseName = originalBaseName,
                extension = targetFormat.extension
            )
            val committed = fileNameGenerator.saveTempFileToPublicMusicDhvani(
                tempFile = tempOutFile,
                extension = targetFormat.extension,
                mimeType = targetFormat.mimeType,
                durationMs = computedDurationMs,
                explicitGeneratedName = convertedName
            )

            val bitrateKbps = if (targetFormat == ConverterTargetFormat.WAV) {
                (outSampleRate * outChannels * 16) / 1000
            } else {
                targetFormat.bitrateBps / 1000
            }

            val entity = RecordingEntity(
                displayNameWithExt = committed.generatedName.displayNameWithExt,
                baseName = committed.generatedName.baseName,
                extension = committed.generatedName.extension,
                mimeType = targetFormat.mimeType,
                mediaStoreUri = committed.uri.toString(),
                durationMs = computedDurationMs,
                sizeBytes = committed.sizeBytes,
                formatLabel = targetFormat.formatLabel,
                sampleRate = outSampleRate,
                bitrateKbps = bitrateKbps,
                noiseCancellationUsed = false,
                createdAt = System.currentTimeMillis(),
                isStarred = false,
                waveformPeaks = downsamplePeaks(collectedPeaks, 48)
            )
            val id = recordingRepository.insert(entity)
            val savedEntity = entity.copy(id = id)

            _progress.value = 1f
            _status.value = ConversionStatus.Success(savedEntity)
            Result.success(savedEntity)
        } catch (t: Throwable) {
            runCatching { encoder?.finishAndClose() }
            runCatching { if (tempOutFile.exists()) tempOutFile.delete() }
            val msg = t.message ?: "Audio conversion failed"
            _progress.value = 0f
            _status.value = ConversionStatus.Error(msg)
            Result.failure(t)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor?.release() }
        }
    }

    private fun updateProgress(
        sourceName: String,
        targetFormat: ConverterTargetFormat,
        value: Float
    ) {
        _progress.value = value
        _status.value = ConversionStatus.Converting(sourceName, targetFormat, value)
    }

    private fun createTargetEncoder(
        outFile: File,
        format: ConverterTargetFormat,
        sampleRate: Int,
        channels: Int
    ): StreamingAudioEncoder = when (format) {
        ConverterTargetFormat.OPUS -> MediaCodecMuxerEncoder(
            outputFile = outFile,
            muxerOutputFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG,
            codecMimeType = MediaFormat.MIMETYPE_AUDIO_OPUS,
            sampleRate = sampleRate,
            channelCount = channels,
            bitrateBps = format.bitrateBps
        )
        ConverterTargetFormat.AAC -> MediaCodecMuxerEncoder(
            outputFile = outFile,
            muxerOutputFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
            codecMimeType = MediaFormat.MIMETYPE_AUDIO_AAC,
            sampleRate = sampleRate,
            channelCount = channels,
            bitrateBps = format.bitrateBps
        )
        ConverterTargetFormat.MP3 -> LameMp3StreamingEncoder(
            outputFile = outFile,
            sampleRate = sampleRate,
            bitrateKbps = format.bitrateBps / 1000,
            channels = channels,
            quality = 2
        )
        ConverterTargetFormat.WAV -> WavStreamingEncoder(
            outputFile = outFile,
            sampleRate = sampleRate,
            channels = channels
        )
        ConverterTargetFormat.AMR_WB -> AmrWbStreamingEncoder(
            outputFile = outFile,
            sampleRate = sampleRate,
            bitrateBps = format.bitrateBps
        )
    }

    private fun resolveDisplayName(uri: Uri): String {
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Dhvani_Audio"
    }

    private fun extractPcm16(
        buffer: ByteBuffer,
        byteSize: Int,
        pcmEncoding: Int
    ): ShortArray {
        val leBuffer = buffer.order(ByteOrder.LITTLE_ENDIAN)
        return if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val floatCount = byteSize / 4
            val out = ShortArray(floatCount)
            for (i in 0 until floatCount) {
                val sample = leBuffer.getFloat().coerceIn(-1f, 1f)
                out[i] = (sample * Short.MAX_VALUE).toInt().toShort()
            }
            out
        } else {
            val shortCount = byteSize / 2
            val out = ShortArray(shortCount)
            for (i in 0 until shortCount) {
                out[i] = leBuffer.getShort()
            }
            out
        }
    }

    private fun computeChunkPeak(samples: ShortArray): Float {
        if (samples.isEmpty()) return 0.04f
        var maxAbs = 0
        for (s in samples) {
            val a = abs(s.toInt())
            if (a > maxAbs) maxAbs = a
        }
        return min(1f, max(0.04f, maxAbs / Short.MAX_VALUE.toFloat()))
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

    private fun MediaFormat.getIntegerOrDefault(key: String, defaultValue: Int): Int =
        if (containsKey(key)) getInteger(key) else defaultValue

    private companion object {
        const val TIMEOUT_US = 10_000L
    }
}

/**
 * Stateful channel mapper (mono/stereo/multi-channel downmix) and linear-interpolation
 * sample-rate resampler maintaining continuous phase across PCM chunks.
 */
private class PcmChannelAndRateAdapter(
    private val inSampleRate: Int,
    private val inChannels: Int,
    private val outSampleRate: Int,
    private val outChannels: Int
) {
    private val ratio = inSampleRate.toDouble() / outSampleRate.toDouble()
    private var prevFrame = FloatArray(outChannels)
    private var hasPrevFrame = false
    private var phase = 0.0

    fun adapt(input: ShortArray): ShortArray {
        if (input.isEmpty() || inChannels <= 0) return ShortArray(0)
        val inFrames = input.size / inChannels
        if (inFrames <= 0) return ShortArray(0)

        // Step 1: Map input channels -> outChannels (interleaved float frames)
        val mapped = FloatArray(inFrames * outChannels)
        for (f in 0 until inFrames) {
            val baseIn = f * inChannels
            val baseOut = f * outChannels
            when {
                outChannels == 1 && inChannels == 1 -> {
                    mapped[baseOut] = input[baseIn].toFloat()
                }
                outChannels == 1 && inChannels >= 2 -> {
                    var sum = 0f
                    for (c in 0 until inChannels) sum += input[baseIn + c]
                    mapped[baseOut] = sum / inChannels
                }
                outChannels == 2 && inChannels == 1 -> {
                    val v = input[baseIn].toFloat()
                    mapped[baseOut] = v
                    mapped[baseOut + 1] = v
                }
                outChannels == 2 && inChannels == 2 -> {
                    mapped[baseOut] = input[baseIn].toFloat()
                    mapped[baseOut + 1] = input[baseIn + 1].toFloat()
                }
                else -> {
                    // > 2 channels downmixed to stereo L/R
                    var left = 0f
                    var right = 0f
                    for (c in 0 until inChannels) {
                        if (c % 2 == 0) left += input[baseIn + c] else right += input[baseIn + c]
                    }
                    val leftCount = (inChannels + 1) / 2
                    val rightCount = (inChannels / 2).coerceAtLeast(1)
                    mapped[baseOut] = left / leftCount
                    mapped[baseOut + 1] = right / rightCount
                }
            }
        }

        // Fast path: identical sample rate
        if (inSampleRate == outSampleRate) {
            val direct = ShortArray(mapped.size)
            for (i in mapped.indices) {
                direct[i] = mapped[i].toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            return direct
        }

        // Step 2: Linear-interpolation resampling across frame boundaries
        val estimatedOutFrames = ((inFrames / ratio) + 4).toInt().coerceAtLeast(1)
        val outList = ArrayList<Short>(estimatedOutFrames * outChannels)

        var pos = phase
        while (pos < inFrames - 1) {
            val idx0 = floor(pos).toInt()
            val frac = (pos - idx0).toFloat()

            for (c in 0 until outChannels) {
                val s0 = if (idx0 < 0) {
                    if (hasPrevFrame) prevFrame[c] else mapped[c]
                } else {
                    mapped[idx0 * outChannels + c]
                }
                val s1 = mapped[(idx0 + 1) * outChannels + c]
                val interp = s0 + (s1 - s0) * frac
                outList.add(
                    interp.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                )
            }
            pos += ratio
        }

        val lastBase = (inFrames - 1) * outChannels
        for (c in 0 until outChannels) {
            prevFrame[c] = mapped[lastBase + c]
        }
        hasPrevFrame = true
        phase = pos - inFrames

        return outList.toShortArray()
    }
}
