package `in`.satishyadav.dhvani.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import `in`.satishyadav.dhvani.jni.LameEncoderJni
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

interface StreamingAudioEncoder {
    fun encodePcm(pcm: ShortArray, sampleCount: Int)
    fun finishAndClose()
}

/**
 * Streams 16-bit mono PCM directly into Android MediaCodec + MediaMuxer
 * (used for OPUS 48k/16k in OGG and AAC-LC 44.1k in M4A).
 */
class MediaCodecMuxerEncoder(
    outputFile: File,
    muxerOutputFormat: Int,
    codecMimeType: String,
    private val sampleRate: Int,
    channelCount: Int,
    bitrateBps: Int
) : StreamingAudioEncoder {

    private val codec: MediaCodec
    private val muxer: MediaMuxer
    private var trackIndex = -1
    private var muxerStarted = false
    private var totalSamplesQueued = 0L
    private val bufferInfo = MediaCodec.BufferInfo()

    init {
        val format = MediaFormat.createAudioFormat(codecMimeType, sampleRate, channelCount).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32 * 1024)
            if (codecMimeType == MediaFormat.MIMETYPE_AUDIO_AAC) {
                setInteger(
                    MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC
                )
            }
        }
        codec = MediaCodec.createEncoderByType(codecMimeType)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        muxer = MediaMuxer(outputFile.absolutePath, muxerOutputFormat)
    }

    override fun encodePcm(pcm: ShortArray, sampleCount: Int) {
        var sampleOffset = 0
        while (sampleOffset < sampleCount) {
            val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
            if (inputIndex >= 0) {
                val inputBuffer = codec.getInputBuffer(inputIndex) ?: break
                inputBuffer.clear()
                inputBuffer.order(ByteOrder.LITTLE_ENDIAN)

                val maxShortsForBuffer = inputBuffer.remaining() / 2
                val shortsToWrite = minOf(sampleCount - sampleOffset, maxShortsForBuffer)
                for (i in 0 until shortsToWrite) {
                    inputBuffer.putShort(pcm[sampleOffset + i])
                }

                val ptsUs = (totalSamplesQueued * 1_000_000L) / sampleRate
                codec.queueInputBuffer(inputIndex, 0, shortsToWrite * 2, ptsUs, 0)
                totalSamplesQueued += shortsToWrite
                sampleOffset += shortsToWrite
            }
            drainCodec(endOfStream = false)
        }
    }

    override fun finishAndClose() {
        runCatching {
            val inputIndex = codec.dequeueInputBuffer(EOS_TIMEOUT_US)
            if (inputIndex >= 0) {
                val ptsUs = (totalSamplesQueued * 1_000_000L) / sampleRate
                codec.queueInputBuffer(
                    inputIndex,
                    0,
                    0,
                    ptsUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
            }
            drainCodec(endOfStream = true)
        }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        if (muxerStarted) {
            runCatching { muxer.stop() }
        }
        runCatching { muxer.release() }
    }

    private fun drainCodec(endOfStream: Boolean) {
        var loops = 0
        while (loops < 256) {
            loops++
            val outputIndex = codec.dequeueOutputBuffer(
                bufferInfo,
                if (endOfStream) EOS_TIMEOUT_US else 0L
            )
            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                outputIndex >= 0 -> {
                    val encodedData: ByteBuffer? = codec.getOutputBuffer(outputIndex)
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (!isConfig && bufferInfo.size > 0 && encodedData != null && muxerStarted) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                    }
                    val eosReached = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    codec.releaseOutputBuffer(outputIndex, false)
                    if (eosReached) break
                }
            }
        }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val EOS_TIMEOUT_US = 50_000L
    }
}

/**
 * Streams 16 kHz mono PCM directly into Android MediaCodec (audio/amr-wb, 23.85 kbps)
 * and writes an RFC 4867 compliant ".awb" file with the 9-byte "#!AMR-WB\n" header.
 */
class AmrWbStreamingEncoder(
    outputFile: File,
    private val sampleRate: Int = 16000,
    bitrateBps: Int = 23850
) : StreamingAudioEncoder {

    private val codec: MediaCodec
    private val outStream: BufferedOutputStream
    private var totalSamplesQueued = 0L
    private val bufferInfo = MediaCodec.BufferInfo()

    init {
        outStream = BufferedOutputStream(FileOutputStream(outputFile), 16 * 1024)
        outStream.write(AMR_WB_HEADER)

        val format = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AMR_WB,
            sampleRate,
            1
        ).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AMR_WB)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
    }

    override fun encodePcm(pcm: ShortArray, sampleCount: Int) {
        var sampleOffset = 0
        while (sampleOffset < sampleCount) {
            val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
            if (inputIndex >= 0) {
                val inputBuffer = codec.getInputBuffer(inputIndex) ?: break
                inputBuffer.clear()
                inputBuffer.order(ByteOrder.LITTLE_ENDIAN)

                val maxShorts = inputBuffer.remaining() / 2
                val shortsToWrite = minOf(sampleCount - sampleOffset, maxShorts)
                for (i in 0 until shortsToWrite) {
                    inputBuffer.putShort(pcm[sampleOffset + i])
                }

                val ptsUs = (totalSamplesQueued * 1_000_000L) / sampleRate
                codec.queueInputBuffer(inputIndex, 0, shortsToWrite * 2, ptsUs, 0)
                totalSamplesQueued += shortsToWrite
                sampleOffset += shortsToWrite
            }
            drainCodec(endOfStream = false)
        }
    }

    override fun finishAndClose() {
        runCatching {
            val inputIndex = codec.dequeueInputBuffer(EOS_TIMEOUT_US)
            if (inputIndex >= 0) {
                val ptsUs = (totalSamplesQueued * 1_000_000L) / sampleRate
                codec.queueInputBuffer(
                    inputIndex,
                    0,
                    0,
                    ptsUs,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
            }
            drainCodec(endOfStream = true)
        }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { outStream.flush() }
        runCatching { outStream.close() }
    }

    private fun drainCodec(endOfStream: Boolean) {
        var loops = 0
        val scratch = ByteArray(4096)
        while (loops < 256) {
            loops++
            val outputIndex = codec.dequeueOutputBuffer(
                bufferInfo,
                if (endOfStream) EOS_TIMEOUT_US else 0L
            )
            when {
                outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                }
                outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                outputIndex >= 0 -> {
                    val encodedData = codec.getOutputBuffer(outputIndex)
                    val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (!isConfig && bufferInfo.size > 0 && encodedData != null) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        val len = bufferInfo.size
                        val temp = if (len <= scratch.size) scratch else ByteArray(len)
                        encodedData.get(temp, 0, len)
                        outStream.write(temp, 0, len)
                    }
                    val eosReached = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    codec.releaseOutputBuffer(outputIndex, false)
                    if (eosReached) break
                }
            }
        }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val EOS_TIMEOUT_US = 50_000L
        val AMR_WB_HEADER = "#!AMR-WB\n".toByteArray(Charsets.US_ASCII)
    }
}

/**
 * Streams mono or stereo 16-bit PCM directly into native libmp3lame 3.100 via [LameEncoderJni].
 */
class LameMp3StreamingEncoder(
    outputFile: File,
    sampleRate: Int = 44100,
    bitrateKbps: Int = 128,
    private val channels: Int = 1,
    quality: Int = 2
) : StreamingAudioEncoder {

    private var lameHandle: Long = LameEncoderJni.init(
        inSampleRate = sampleRate,
        numChannels = channels,
        outSampleRate = sampleRate,
        outBitrateKbps = bitrateKbps,
        quality = quality
    )
    private val outStream = BufferedOutputStream(FileOutputStream(outputFile), 16 * 1024)
    private var mp3Buffer = ByteArray(16 * 1024)

    init {
        if (lameHandle == 0L) {
            outStream.close()
            error("Failed to initialize native LAME MP3 encoder")
        }
    }

    override fun encodePcm(pcm: ShortArray, sampleCount: Int) {
        if (lameHandle == 0L || sampleCount <= 0) return
        val samplesPerChannel = sampleCount / channels.coerceAtLeast(1)
        if (samplesPerChannel <= 0) return

        val requiredCapacity = computeRequiredMp3BufferSize(samplesPerChannel)
        if (mp3Buffer.size < requiredCapacity) {
            mp3Buffer = ByteArray(requiredCapacity)
        }
        val encodedBytes = LameEncoderJni.encodeBufferInterleaved(
            handle = lameHandle,
            pcm = pcm,
            numSamples = samplesPerChannel,
            mp3Out = mp3Buffer
        )
        if (encodedBytes > 0) {
            outStream.write(mp3Buffer, 0, encodedBytes)
        }
    }

    override fun finishAndClose() {
        runCatching {
            if (lameHandle != 0L) {
                val flushed = LameEncoderJni.flush(lameHandle, mp3Buffer)
                if (flushed > 0) {
                    outStream.write(mp3Buffer, 0, flushed)
                }
            }
        }
        runCatching {
            if (lameHandle != 0L) {
                LameEncoderJni.close(lameHandle)
                lameHandle = 0L
            }
        }
        runCatching { outStream.flush() }
        runCatching { outStream.close() }
    }

    companion object {
        /**
         * LAME official worst-case output buffer requirement: 1.25 * num_samples + 7200
         * plus safety headroom.
         */
        fun computeRequiredMp3BufferSize(samplesPerChannel: Int): Int {
            val safeSamples = samplesPerChannel.coerceAtLeast(0)
            return 7200 + (safeSamples * 5) / 4 + 1024
        }
    }
}

/**
 * Streams 16-bit PCM directly into a standard 44-byte RIFF/WAVE PCM file,
 * patching the RIFF chunk size and data subchunk size on [finishAndClose].
 */
class WavStreamingEncoder(
    private val outputFile: File,
    private val sampleRate: Int,
    private val channels: Int
) : StreamingAudioEncoder {

    private val outStream = BufferedOutputStream(FileOutputStream(outputFile), 32 * 1024)
    private var byteScratch = ByteArray(8192)
    private var totalPcmBytes = 0L

    init {
        outStream.write(buildWavHeader(0L))
    }

    override fun encodePcm(pcm: ShortArray, sampleCount: Int) {
        if (sampleCount <= 0) return
        val byteCount = sampleCount * 2
        if (byteScratch.size < byteCount) {
            byteScratch = ByteArray(byteCount)
        }
        var outIdx = 0
        for (i in 0 until sampleCount) {
            val s = pcm[i].toInt()
            byteScratch[outIdx++] = (s and 0xFF).toByte()
            byteScratch[outIdx++] = ((s shr 8) and 0xFF).toByte()
        }
        outStream.write(byteScratch, 0, byteCount)
        totalPcmBytes += byteCount
    }

    override fun finishAndClose() {
        runCatching { outStream.flush() }
        runCatching { outStream.close() }
        runCatching {
            RandomAccessFile(outputFile, "rw").use { raf ->
                raf.seek(0L)
                raf.write(buildWavHeader(totalPcmBytes))
            }
        }
    }

    private fun buildWavHeader(pcmDataBytes: Long): ByteArray {
        val totalDataLen = (pcmDataBytes + 36L).coerceAtMost(0xFFFFFFFFL)
        val dataLen = pcmDataBytes.coerceAtMost(0xFFFFFFFFL)
        val byteRate = sampleRate.toLong() * channels * 2L
        val blockAlign = (channels * 2).toShort()

        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen.toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM fmt subchunk size
            putShort(1.toShort()) // AudioFormat = 1 (PCM)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate.toInt())
            putShort(blockAlign)
            putShort(16.toShort()) // BitsPerSample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataLen.toInt())
        }.array()
    }
}
