#include <jni.h>
#include <string>
#include <vector>

#include "whisper.h"

extern "C" JNIEXPORT jlong JNICALL
Java_np_paisaledger_VoiceEngine_openModel(JNIEnv *env, jclass, jstring path) {
    const char *filename = env->GetStringUTFChars(path, nullptr);
    if (filename == nullptr) return 0;
    auto options = whisper_context_default_params();
    options.use_gpu = false;
    auto *context = whisper_init_from_file_with_params(filename, options);
    env->ReleaseStringUTFChars(path, filename);
    return reinterpret_cast<jlong>(context);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_np_paisaledger_VoiceEngine_transcribe(JNIEnv *env, jclass, jlong model,
                                         jshortArray samples, jint threads) {
    auto *context = reinterpret_cast<whisper_context *>(model);
    const auto length = env->GetArrayLength(samples);
    std::vector<jshort> pcm(length);
    env->GetShortArrayRegion(samples, 0, length, pcm.data());
    if (env->ExceptionCheck()) return nullptr;
    std::vector<float> audio(length);
    for (int i = 0; i < length; i++) audio[i] = pcm[i] / 32768.0f;

    auto options = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    options.language = "ne";
    options.n_threads = threads;
    // Allow up to 10 seconds of speech plus padding while limiting encoder work.
    options.audio_ctx = 768;
    options.max_tokens = 90;
    options.greedy.best_of = 1;
    options.temperature_inc = 0;
    options.print_progress = false;
    options.print_timestamps = false;
    options.no_context = true;
    options.suppress_nst = true;
    if (whisper_full(context, options, audio.data(), length) != 0) return nullptr;

    std::string text;
    for (int i = 0; i < whisper_full_n_segments(context); i++) {
        text += whisper_full_get_segment_text(context, i);
    }

    auto result = env->NewByteArray(static_cast<jsize>(text.size()));
    if (result != nullptr && !text.empty()) {
        env->SetByteArrayRegion(result, 0, static_cast<jsize>(text.size()),
                                reinterpret_cast<const jbyte *>(text.data()));
    }
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_np_paisaledger_VoiceEngine_closeModel(JNIEnv *, jclass, jlong model) {
    whisper_free(reinterpret_cast<whisper_context *>(model));
}
