#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include "tinyasr.h"

static void throw_error(JNIEnv *env, const char *fallback, const char *message) {
    if (!message || !message[0]) message = fallback;
    jclass cls = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (cls) (*env)->ThrowNew(env, cls, message);
}

JNIEXPORT jint JNICALL
Java_app_murmur_voice_asr_TinyAsrBridge_nativeVersion(JNIEnv *env, jclass clazz) {
    return (jint) tinyasr_version();
}

JNIEXPORT jlong JNICALL
Java_app_murmur_voice_asr_TinyAsrBridge_nativeLoad(JNIEnv *env, jclass clazz,
        jstring asr_path, jstring vad_path, jstring para_path, jint threads) {
    const char *asr = (*env)->GetStringUTFChars(env, asr_path, NULL);
    const char *vad = (*env)->GetStringUTFChars(env, vad_path, NULL);
    const char *para = para_path ? (*env)->GetStringUTFChars(env, para_path, NULL) : NULL;
    char err[1024] = {0};
    tinyasr_models *models = tinyasr_load_file(asr, vad, err, sizeof(err));
    if (models && para) {
        char para_err[512] = {0};
        if (!tinyasr_set_para_file(models, para, para_err, sizeof(para_err))) {
            tinyasr_free(models);
            models = NULL;
            snprintf(err, sizeof(err), "%s", para_err);
        }
    }
    if (models && threads > 0) tinyasr_set_threads(models, (uint32_t) threads);
    if (asr) (*env)->ReleaseStringUTFChars(env, asr_path, asr);
    if (vad) (*env)->ReleaseStringUTFChars(env, vad_path, vad);
    if (para) (*env)->ReleaseStringUTFChars(env, para_path, para);
    if (!models) throw_error(env, "Could not load speech models", err);
    return (jlong) (intptr_t) models;
}

JNIEXPORT void JNICALL
Java_app_murmur_voice_asr_TinyAsrBridge_nativeFreeModels(JNIEnv *env, jclass clazz, jlong handle) {
    if (handle) tinyasr_free((tinyasr_models *) (intptr_t) handle);
}

JNIEXPORT jlong JNICALL
Java_app_murmur_voice_asr_TinyAsrBridge_nativeNewSession(JNIEnv *env, jclass clazz,
        jlong models, jstring language, jint beam) {
    const char *lang = (*env)->GetStringUTFChars(env, language, NULL);
    char err[1024] = {0};
    tinyasr_session *session = tinyasr_session_new(
        (tinyasr_models *) (intptr_t) models, lang, NULL, (uint32_t) beam, 0, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, language, lang);
    if (!session) throw_error(env, "Could not start recognition", err);
    return (jlong) (intptr_t) session;
}

JNIEXPORT jstring JNICALL
Java_app_murmur_voice_asr_TinyAsrBridge_nativePush(JNIEnv *env, jclass clazz,
        jlong session, jfloatArray samples) {
    jsize n = (*env)->GetArrayLength(env, samples);
    jfloat *pcm = (*env)->GetFloatArrayElements(env, samples, NULL);
    const char *events = tinyasr_session_push((tinyasr_session *) (intptr_t) session, pcm, (size_t) n);
    jstring result = (*env)->NewStringUTF(env, events ? events : "[]");
    (*env)->ReleaseFloatArrayElements(env, samples, pcm, JNI_ABORT);
    return result;
}

JNIEXPORT jstring JNICALL
Java_app_murmur_voice_asr_TinyAsrBridge_nativeFinish(JNIEnv *env, jclass clazz, jlong session) {
    const char *events = tinyasr_session_finish((tinyasr_session *) (intptr_t) session);
    return (*env)->NewStringUTF(env, events ? events : "[]");
}

JNIEXPORT void JNICALL
Java_app_murmur_voice_asr_TinyAsrBridge_nativeFreeSession(JNIEnv *env, jclass clazz, jlong session) {
    if (session) tinyasr_session_free((tinyasr_session *) (intptr_t) session);
}

JNIEXPORT jlong JNICALL
Java_app_murmur_voice_asr_TinyAsrBridge_nativeNewFile(JNIEnv *env, jclass clazz,
        jlong models, jstring language, jint beam) {
    const char *lang = (*env)->GetStringUTFChars(env, language, NULL);
    char err[1024] = {0};
    tinyasr_file *file = tinyasr_file_new(
        (tinyasr_models *) (intptr_t) models, lang, (uint32_t) beam, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, language, lang);
    if (!file) throw_error(env, "Could not transcribe this file", err);
    return (jlong) (intptr_t) file;
}

JNIEXPORT void JNICALL
Java_app_murmur_voice_asr_TinyAsrBridge_nativeFilePush(JNIEnv *env, jclass clazz,
        jlong file, jfloatArray samples) {
    jsize n = (*env)->GetArrayLength(env, samples);
    jfloat *pcm = (*env)->GetFloatArrayElements(env, samples, NULL);
    tinyasr_file_push((tinyasr_file *) (intptr_t) file, pcm, (size_t) n);
    (*env)->ReleaseFloatArrayElements(env, samples, pcm, JNI_ABORT);
}

JNIEXPORT jstring JNICALL
Java_app_murmur_voice_asr_TinyAsrBridge_nativeFileNext(JNIEnv *env, jclass clazz, jlong file) {
    const char *json = tinyasr_file_next((tinyasr_file *) (intptr_t) file);
    return json ? (*env)->NewStringUTF(env, json) : NULL;
}

JNIEXPORT void JNICALL
Java_app_murmur_voice_asr_TinyAsrBridge_nativeFileFinish(JNIEnv *env, jclass clazz, jlong file) {
    tinyasr_file_finish((tinyasr_file *) (intptr_t) file);
}

JNIEXPORT void JNICALL
Java_app_murmur_voice_asr_TinyAsrBridge_nativeFreeFile(JNIEnv *env, jclass clazz, jlong file) {
    if (file) tinyasr_file_free((tinyasr_file *) (intptr_t) file);
}
