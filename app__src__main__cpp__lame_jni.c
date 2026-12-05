#include <jni.h>
#include <stdlib.h>
#include "lame.h"

static lame_t gf = NULL;
static int gch = 2;

JNIEXPORT jint JNICALL Java_com_mehedi_mediva_Lame_init(JNIEnv *env, jobject thiz,
                                                      jint rate, jint ch, jint kbps, jint quality) {
    if (gf) { lame_close(gf); gf = NULL; }
    gf = lame_init();
    if (!gf) return -1;
    gch = ch;
    lame_set_in_samplerate(gf, rate);
    lame_set_num_channels(gf, ch);
    lame_set_mode(gf, ch == 1 ? MONO : JOINT_STEREO);
    lame_set_VBR(gf, vbr_off);
    lame_set_brate(gf, kbps);
    lame_set_quality(gf, quality);
    return lame_init_params(gf);
}

JNIEXPORT jint JNICALL Java_com_mehedi_mediva_Lame_encode(JNIEnv *env, jobject thiz,
                                                        jshortArray pcm, jint frames, jbyteArray out) {
    if (!gf) return -1;
    jshort *p = (*env)->GetShortArrayElements(env, pcm, NULL);
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    jsize outSize = (*env)->GetArrayLength(env, out);
    int n;
    if (gch == 1) n = lame_encode_buffer(gf, p, p, frames, (unsigned char *) o, outSize);
    else n = lame_encode_buffer_interleaved(gf, p, frames, (unsigned char *) o, outSize);
    (*env)->ReleaseShortArrayElements(env, pcm, p, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, out, o, 0);
    return n;
}

JNIEXPORT jint JNICALL Java_com_mehedi_mediva_Lame_flush(JNIEnv *env, jobject thiz, jbyteArray out) {
    if (!gf) return -1;
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    jsize outSize = (*env)->GetArrayLength(env, out);
    int n = lame_encode_flush(gf, (unsigned char *) o, outSize);
    (*env)->ReleaseByteArrayElements(env, out, o, 0);
    return n;
}

JNIEXPORT void JNICALL Java_com_mehedi_mediva_Lame_close(JNIEnv *env, jobject thiz) {
    if (gf) { lame_close(gf); gf = NULL; }
}
