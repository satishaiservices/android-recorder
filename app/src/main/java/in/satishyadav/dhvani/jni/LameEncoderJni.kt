package `in`.satishyadav.dhvani.jni

/**
 * JNI bridge to the native libmp3lame 3.100 encoder compiled as libdhvanilame.so.
 */
object LameEncoderJni {
    init {
        System.loadLibrary("dhvanilame")
    }

    external fun init(
        inSampleRate: Int,
        numChannels: Int,
        outSampleRate: Int,
        outBitrateKbps: Int,
        quality: Int
    ): Long

    external fun encodeBufferInterleaved(
        handle: Long,
        pcm: ShortArray,
        numSamples: Int,
        mp3Out: ByteArray
    ): Int

    external fun flush(
        handle: Long,
        mp3Out: ByteArray
    ): Int

    external fun close(handle: Long)
}
