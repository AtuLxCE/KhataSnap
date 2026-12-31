#include <android/log.h>
#include <jni.h>
#include <memory>
#include <string>
#include <vector>

#include "tinyasr.h"

extern "C" JNIEXPORT jlong JNICALL
Java_np_paisaledger_VoiceEngine_openEnglish(JNIEnv *env, jclass, jstring modelPath, jstring vadPath) {
    const char *model = env->GetStringUTFChars(modelPath, nullptr);
    if (model == nullptr) return 0;
    const char *vad = env->GetStringUTFChars(vadPath, nullptr);
    char error[256]{};
    tinyasr_models *context = vad == nullptr ? nullptr : tinyasr_load_file(model, vad, error, sizeof(error));
    if (vad != nullptr) env->ReleaseStringUTFChars(vadPath, vad);
    env->ReleaseStringUTFChars(modelPath, model);
    if (context == nullptr && error[0] != '\0') {
        __android_log_print(ANDROID_LOG_ERROR, "PaisaSpeech", "TinyASR could not load: %s", error);
    }
    return reinterpret_cast<jlong>(context);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_np_paisaledger_VoiceEngine_transcribeEnglish(JNIEnv *env, jclass, jlong model, jshortArray samples, jint threads) {
    auto *context = reinterpret_cast<tinyasr_models *>(model);
    tinyasr_set_threads(context, static_cast<uint32_t>(threads));
    char error[256]{};
    std::unique_ptr<tinyasr_file, decltype(&tinyasr_file_free)> audio(
        tinyasr_file_new(context, "en", 4, error, sizeof(error)), tinyasr_file_free);
    if (!audio) {
        __android_log_print(ANDROID_LOG_ERROR, "PaisaSpeech", "TinyASR could not decode: %s", error);
        return nullptr;
    }
    const auto length = env->GetArrayLength(samples);
    std::vector<jshort> pcm(length);
    env->GetShortArrayRegion(samples, 0, length, pcm.data());
    if (env->ExceptionCheck()) return nullptr;
    std::vector<float> floats(length);
    for (int i = 0; i < length; i++) floats[i] = pcm[i] / 32768.0f;
    tinyasr_file_push(audio.get(), floats.data(), floats.size());
    tinyasr_file_finish(audio.get());

    std::string chunks = "[";
    while (const char *chunk = tinyasr_file_next(audio.get())) {
        if (chunks.size() > 1) chunks += ",";
        chunks += chunk;
    }
    chunks += ']';
    auto result = env->NewByteArray(static_cast<jsize>(chunks.size()));
    if (result != nullptr) {
        env->SetByteArrayRegion(result, 0, static_cast<jsize>(chunks.size()),
                                reinterpret_cast<const jbyte *>(chunks.data()));
    }
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_np_paisaledger_VoiceEngine_closeEnglish(JNIEnv *, jclass, jlong model) {
    tinyasr_free(reinterpret_cast<tinyasr_models *>(model));
}
