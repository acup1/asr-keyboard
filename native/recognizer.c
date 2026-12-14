#include <fcntl.h>
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include "tinyasr.h"

typedef struct {
    void *data;
    size_t size;
} MappedFile;

static MappedFile map_file(JNIEnv *env, jstring path) {
    MappedFile file = {0};
    const char *name = (*env)->GetStringUTFChars(env, path, NULL);
    if (!name) return file;
    int fd = open(name, O_RDONLY | O_CLOEXEC);
    (*env)->ReleaseStringUTFChars(env, path, name);
    if (fd < 0) return file;
    struct stat status;
    if (fstat(fd, &status) == 0 && status.st_size > 0) {
        size_t size = (size_t)status.st_size;
        void *data = mmap(NULL, size, PROT_READ, MAP_PRIVATE, fd, 0);
        if (data != MAP_FAILED) file = (MappedFile){data, size};
    }
    close(fd);
    return file;
}

static void io_error(JNIEnv *env, const char *message) {
    if ((*env)->ExceptionCheck(env)) return;
    jclass error = (*env)->FindClass(env, "java/io/IOException");
    if (error) (*env)->ThrowNew(env, error, message);
}

JNIEXPORT jlong JNICALL
Java_io_github_asrkeyboard_Recognition_load(JNIEnv *env, jclass type,
                                          jstring model_path, jstring vad_path) {
    (void)type;
    MappedFile model = map_file(env, model_path);
    char error[256] = "Cannot read the model files";
    tinyasr_models *models = NULL;
    if (model.data) {
        MappedFile vad = map_file(env, vad_path);
        if (vad.data) {
            models = tinyasr_load(model.data, model.size, vad.data, vad.size, error, sizeof(error));
            munmap(vad.data, vad.size);
        }
        munmap(model.data, model.size);
    }
    if (!models) io_error(env, error);
    return (jlong)(intptr_t)models;
}

JNIEXPORT jlong JNICALL
Java_io_github_asrkeyboard_Recognition_start(JNIEnv *env, jclass type, jlong model,
                                           jstring languages, jstring start_language) {
    (void)type;
    const char *langs = (*env)->GetStringUTFChars(env, languages, NULL);
    if (!langs) return 0;
    const char *initial = (*env)->GetStringUTFChars(env, start_language, NULL);
    tinyasr_session *session = NULL;
    if (initial) {
        session = tinyasr_session_new((tinyasr_models *)(intptr_t)model, langs, initial, NULL, 0, 1);
        (*env)->ReleaseStringUTFChars(env, start_language, initial);
    }
    (*env)->ReleaseStringUTFChars(env, languages, langs);
    if (!session) io_error(env, "Cannot start streaming recognition");
    return (jlong)(intptr_t)session;
}

static jbyteArray events(JNIEnv *env, const char *json) {
    if (!json) {
        io_error(env, "No recognition events");
        return NULL;
    }
    jsize size = (jsize)strlen(json);
    jbyteArray bytes = (*env)->NewByteArray(env, size);
    if (bytes) (*env)->SetByteArrayRegion(env, bytes, 0, size, (const jbyte *)json);
    return bytes;
}

JNIEXPORT jbyteArray JNICALL
Java_io_github_asrkeyboard_Recognition_push(JNIEnv *env, jclass type, jlong session,
                                          jshortArray audio, jint offset, jint count) {
    (void)type;
    jshort samples[2048];
    float pcm[2048];
    if (count <= 0 || count > 2048 || offset < 0 ||
            offset > (*env)->GetArrayLength(env, audio) - count) {
        io_error(env, "Invalid audio segment");
        return NULL;
    }
    (*env)->GetShortArrayRegion(env, audio, offset, count, samples);
    if ((*env)->ExceptionCheck(env)) return NULL;
    for (jint i = 0; i < count; ++i) pcm[i] = samples[i] / 32768.0f;
    return events(env, tinyasr_session_push((tinyasr_session *)(intptr_t)session, pcm, (size_t)count));
}

JNIEXPORT jbyteArray JNICALL
Java_io_github_asrkeyboard_Recognition_finish(JNIEnv *env, jclass type, jlong session) {
    (void)type;
    return events(env, tinyasr_session_finish((tinyasr_session *)(intptr_t)session));
}

JNIEXPORT void JNICALL
Java_io_github_asrkeyboard_Recognition_end(JNIEnv *env, jclass type, jlong session) {
    (void)env;
    (void)type;
    tinyasr_session_free((tinyasr_session *)(intptr_t)session);
}

JNIEXPORT void JNICALL
Java_io_github_asrkeyboard_Recognition_unload(JNIEnv *env, jclass type, jlong model) {
    (void)env;
    (void)type;
    tinyasr_free((tinyasr_models *)(intptr_t)model);
}
