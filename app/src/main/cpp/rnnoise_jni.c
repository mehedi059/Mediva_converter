#include <jni.h>
#include <stdlib.h>
#include "rnnoise.h"

#define FRAME 480

static DenoiseState *st = NULL;

JNIEXPORT jint JNICALL Java_com_mehedi_mediva_Rnn_open(JNIEnv *env, jobject thiz) {
    if (st) { rnnoise_destroy(st); st = NULL; }
    st = rnnoise_create(NULL);
    return st ? 0 : -1;
}

/* pcm: 16-bit mono 48 kHz, len must be a multiple of 480. strength 0..1 mixes clean and original. */
JNIEXPORT void JNICALL Java_com_mehedi_mediva_Rnn_process(JNIEnv *env, jobject thiz,
                                                         jshortArray pcm, jint len, jfloat strength) {
    if (!st) return;
    jshort *p = (*env)->GetShortArrayElements(env, pcm, NULL);
    float in[FRAME], out[FRAME];
    for (int f = 0; f + FRAME <= len; f += FRAME) {
        for (int i = 0; i < FRAME; i++) in[i] = (float) p[f + i];
        rnnoise_process_frame(st, out, in);
        for (int i = 0; i < FRAME; i++) {
            float v = in[i] + strength * (out[i] - in[i]);
            if (v > 32767.f) v = 32767.f;
            if (v < -32768.f) v = -32768.f;
            p[f + i] = (jshort) v;
        }
    }
    (*env)->ReleaseShortArrayElements(env, pcm, p, 0);
}

JNIEXPORT void JNICALL Java_com_mehedi_mediva_Rnn_close(JNIEnv *env, jobject thiz) {
    if (st) { rnnoise_destroy(st); st = NULL; }
}
