#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include "lame.h"

#define JNI_FN(name) Java_tw_vic_audiocutter_Mp3Encoder_##name

/* Returns a handle (lame_t) or 0 on failure. title may be null (UTF-16 Java string). */
JNIEXPORT jlong JNICALL JNI_FN(nativeInit)(JNIEnv *env, jclass clazz,
        jint sampleRate, jint channels, jint bitrateKbps, jint quality, jstring title) {
    lame_t gf = lame_init();
    if (!gf) return 0;
    lame_set_in_samplerate(gf, sampleRate);
    lame_set_num_channels(gf, channels);
    lame_set_mode(gf, channels == 1 ? MONO : JOINT_STEREO);
    lame_set_VBR(gf, vbr_off);
    lame_set_brate(gf, bitrateKbps);
    lame_set_quality(gf, quality);          /* 2 = high, 5 = default, 7 = fast */
    lame_set_bWriteVbrTag(gf, 0);           /* streaming output: no Xing/Info frame */

    if (title != NULL) {
        const jchar *chars = (*env)->GetStringChars(env, title, NULL);
        jsize len = (*env)->GetStringLength(env, title);
        if (chars && len > 0) {
            unsigned short *buf = (unsigned short *) malloc(sizeof(unsigned short) * (len + 2));
            if (buf) {
                buf[0] = 0xFEFF;                /* BOM required by LAME */
                for (jsize i = 0; i < len; i++) buf[i + 1] = (unsigned short) chars[i];
                buf[len + 1] = 0;
                id3tag_init(gf);
                id3tag_add_v2(gf);
                id3tag_v2_only(gf);
                id3tag_set_textinfo_utf16(gf, "TIT2", buf);
                free(buf);
            }
        }
        if (chars) (*env)->ReleaseStringChars(env, title, chars);
    }

    if (lame_init_params(gf) < 0) {
        lame_close(gf);
        return 0;
    }
    return (jlong) (intptr_t) gf;
}

/* pcm: interleaved 16-bit samples; frames = samples per channel. Returns bytes written or <0. */
JNIEXPORT jint JNICALL JNI_FN(nativeEncode)(JNIEnv *env, jclass clazz,
        jlong handle, jshortArray pcm, jint frames, jint channels, jbyteArray out) {
    lame_t gf = (lame_t) (intptr_t) handle;
    if (!gf || frames <= 0) return 0;
    jshort *in = (*env)->GetShortArrayElements(env, pcm, NULL);
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    jsize outLen = (*env)->GetArrayLength(env, out);
    int n;
    if (channels == 1) {
        n = lame_encode_buffer(gf, in, in, frames, (unsigned char *) o, outLen);
    } else {
        n = lame_encode_buffer_interleaved(gf, in, frames, (unsigned char *) o, outLen);
    }
    (*env)->ReleaseShortArrayElements(env, pcm, in, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, out, o, 0);
    return n;
}

JNIEXPORT jint JNICALL JNI_FN(nativeFlush)(JNIEnv *env, jclass clazz, jlong handle, jbyteArray out) {
    lame_t gf = (lame_t) (intptr_t) handle;
    if (!gf) return 0;
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    jsize outLen = (*env)->GetArrayLength(env, out);
    int n = lame_encode_flush(gf, (unsigned char *) o, outLen);
    (*env)->ReleaseByteArrayElements(env, out, o, 0);
    return n;
}

JNIEXPORT void JNICALL JNI_FN(nativeClose)(JNIEnv *env, jclass clazz, jlong handle) {
    lame_t gf = (lame_t) (intptr_t) handle;
    if (gf) lame_close(gf);
}

JNIEXPORT jstring JNICALL JNI_FN(nativeVersion)(JNIEnv *env, jclass clazz) {
    return (*env)->NewStringUTF(env, get_lame_version());
}
