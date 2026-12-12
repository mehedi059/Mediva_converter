#include <jni.h>
#include <math.h>
#include <stdlib.h>
#include "rnnoise.h"

#define FRAME 480

static DenoiseState *st = NULL;
static float gate_gain = 1.f;
static float main_level = 0.f;
static int hold = 0;

JNIEXPORT jint JNICALL Java_com_mehedi_mediva_Rnn_open(JNIEnv *env, jobject thiz) {
    if (st) { rnnoise_destroy(st); st = NULL; }
    st = rnnoise_create(NULL);
    gate_gain = 1.f; main_level = 0.f; hold = 0;
    return st ? 0 : -1;
}

/*
 * pcm: 16-bit mono 48 kHz, len multiple of 480.
 * strength 0..1  : mix of cleaned and original signal.
 * gateDb         : how much to silence frames without speech (0 = off).
 * focusDb        : if > 0, speech weaker than (main voice level - focusDb) is treated as background and silenced.
 */
JNIEXPORT void JNICALL Java_com_mehedi_mediva_Rnn_process(JNIEnv *env, jobject thiz,
        jshortArray pcm, jint len, jfloat strength, jfloat gateDb, jfloat focusDb) {
    if (!st) return;
    jshort *p = (*env)->GetShortArrayElements(env, pcm, NULL);
    float in[FRAME], out[FRAME];
    float floor_gain = gateDb > 0.f ? powf(10.f, -gateDb / 20.f) : 1.f;
    float focus_floor = floor_gain < 1.f ? floor_gain : 0.12f;
    float focus_ratio = focusDb > 0.f ? powf(10.f, -focusDb / 20.f) : 0.f;
    for (int f = 0; f + FRAME <= len; f += FRAME) {
        for (int i = 0; i < FRAME; i++) in[i] = (float) p[f + i];
        float vad = rnnoise_process_frame(st, out, in);

        double e = 0.0;
        for (int i = 0; i < FRAME; i++) e += (double) out[i] * out[i];
        float rms = sqrtf((float) (e / FRAME));

        if (vad > 0.7f) {
            if (rms > main_level) main_level += 0.2f * (rms - main_level);
            else main_level += 0.003f * (rms - main_level);
        }

        float target = 1.f;
        if (vad < 0.35f) {
            if (hold > 0) hold--;
            else target = floor_gain;
        } else {
            hold = 15;
            if (focus_ratio > 0.f && main_level > 30.f && rms < main_level * focus_ratio) target = focus_floor;
        }
        if (target > gate_gain) gate_gain += (target - gate_gain) * 0.5f;
        else gate_gain += (target - gate_gain) * 0.15f;

        for (int i = 0; i < FRAME; i++) {
            float v = (in[i] + strength * (out[i] - in[i])) * gate_gain;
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
