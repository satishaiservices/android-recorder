#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <android/log.h>
#include "lame.h"

#define LOG_TAG "DhvaniLameJNI"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

JNIEXPORT jlong JNICALL
Java_in_satishyadav_dhvani_jni_LameEncoderJni_init(
        JNIEnv *env,
        jobject thiz,
        jint inSampleRate,
        jint numChannels,
        jint outSampleRate,
        jint outBitrateKbps,
        jint quality
) {
    (void) env;
    (void) thiz;

    lame_global_flags *gfp = lame_init();
    if (gfp == NULL) {
        LOGE("lame_init() failed");
        return 0L;
    }

    int channels = (numChannels == 2) ? 2 : 1;
    lame_set_in_samplerate(gfp, (int) inSampleRate);
    lame_set_num_channels(gfp, channels);
    lame_set_out_samplerate(gfp, (int) outSampleRate);
    lame_set_brate(gfp, (int) outBitrateKbps);
    lame_set_quality(gfp, (int) quality);
    lame_set_mode(gfp, (channels == 1) ? MONO : JOINT_STEREO);
    lame_set_VBR(gfp, vbr_off);

    if (lame_init_params(gfp) < 0) {
        LOGE("lame_init_params() failed");
        lame_close(gfp);
        return 0L;
    }

    return (jlong) (intptr_t) gfp;
}

JNIEXPORT jint JNICALL
Java_in_satishyadav_dhvani_jni_LameEncoderJni_encodeBufferInterleaved(
        JNIEnv *env,
        jobject thiz,
        jlong handle,
        jshortArray pcm,
        jint numSamples,
        jbyteArray mp3Out
) {
    (void) thiz;
    if (handle == 0L || pcm == NULL || mp3Out == NULL || numSamples <= 0) {
        return -1;
    }

    lame_global_flags *gfp = (lame_global_flags *) (intptr_t) handle;
    int channels = lame_get_num_channels(gfp);
    jsize pcmLen = (*env)->GetArrayLength(env, pcm);
    jsize mp3Len = (*env)->GetArrayLength(env, mp3Out);

    if (pcmLen < (jsize) numSamples * channels || mp3Len <= 0) {
        return -2;
    }

    jshort *pcmBuf = (*env)->GetShortArrayElements(env, pcm, NULL);
    if (pcmBuf == NULL) {
        return -3;
    }

    jbyte *mp3Buf = (*env)->GetByteArrayElements(env, mp3Out, NULL);
    if (mp3Buf == NULL) {
        (*env)->ReleaseShortArrayElements(env, pcm, pcmBuf, JNI_ABORT);
        return -4;
    }

    int encoded;
    if (channels == 1) {
        encoded = lame_encode_buffer(
                gfp,
                (const short *) pcmBuf,
                (const short *) pcmBuf,
                (int) numSamples,
                (unsigned char *) mp3Buf,
                (int) mp3Len
        );
    } else {
        encoded = lame_encode_buffer_interleaved(
                gfp,
                (short *) pcmBuf,
                (int) numSamples,
                (unsigned char *) mp3Buf,
                (int) mp3Len
        );
    }

    (*env)->ReleaseShortArrayElements(env, pcm, pcmBuf, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, mp3Out, mp3Buf, encoded > 0 ? 0 : JNI_ABORT);

    return (jint) encoded;
}

JNIEXPORT jint JNICALL
Java_in_satishyadav_dhvani_jni_LameEncoderJni_flush(
        JNIEnv *env,
        jobject thiz,
        jlong handle,
        jbyteArray mp3Out
) {
    (void) thiz;
    if (handle == 0L || mp3Out == NULL) {
        return -1;
    }

    lame_global_flags *gfp = (lame_global_flags *) (intptr_t) handle;
    jsize mp3Len = (*env)->GetArrayLength(env, mp3Out);
    if (mp3Len <= 0) {
        return -2;
    }

    jbyte *mp3Buf = (*env)->GetByteArrayElements(env, mp3Out, NULL);
    if (mp3Buf == NULL) {
        return -3;
    }

    int flushed = lame_encode_flush(gfp, (unsigned char *) mp3Buf, (int) mp3Len);
    (*env)->ReleaseByteArrayElements(env, mp3Out, mp3Buf, flushed > 0 ? 0 : JNI_ABORT);

    return (jint) flushed;
}

JNIEXPORT void JNICALL
Java_in_satishyadav_dhvani_jni_LameEncoderJni_close(
        JNIEnv *env,
        jobject thiz,
        jlong handle
) {
    (void) env;
    (void) thiz;
    if (handle != 0L) {
        lame_global_flags *gfp = (lame_global_flags *) (intptr_t) handle;
        lame_close(gfp);
    }
}
