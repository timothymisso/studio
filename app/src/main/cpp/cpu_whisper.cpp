#include <jni.h>
#include <algorithm>
#include <atomic>
#include <string>
#include <vector>
#include "whisper.h"

struct Engine {
    whisper_context *context;
    std::atomic<bool> cancelled{false};
};

extern "C" JNIEXPORT jlong JNICALL
Java_it_studio2_audio_CpuWhisper_open(JNIEnv *env, jobject, jstring path) {
    auto params = whisper_context_default_params();
    params.use_gpu = false;
    const char *name = env->GetStringUTFChars(path, nullptr);
    if (!name) return 0;
    auto *context = whisper_init_from_file_with_params(name, params);
    env->ReleaseStringUTFChars(path, name);
    return context ? reinterpret_cast<jlong>(new Engine{context}) : 0;
}

extern "C" JNIEXPORT void JNICALL
Java_it_studio2_audio_CpuWhisper_close(JNIEnv *, jobject, jlong handle) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (!engine) return;
    whisper_free(engine->context);
    delete engine;
}

extern "C" JNIEXPORT void JNICALL
Java_it_studio2_audio_CpuWhisper_setCancelled(JNIEnv *, jobject, jlong handle, jboolean cancelled) {
    if (handle) reinterpret_cast<Engine *>(handle)->cancelled.store(cancelled);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_it_studio2_audio_CpuWhisper_decode(JNIEnv *env, jobject, jlong handle, jshortArray pcm,
                                       jbyteArray prompt, jstring language, jint threads, jboolean preview) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (!engine) return nullptr;
    auto params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    if (preview) {
        // 50 encoder positions per second plus a margin for the last syllable.
        params.audio_ctx = std::min(1500, 100 + env->GetArrayLength(pcm) / 320);
        params.single_segment = true;
        params.no_timestamps = true;
    }
    params.n_threads = threads;
    params.greedy.best_of = 1;
    params.temperature_inc = 0;
    params.no_context = true;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.abort_callback = [](void *data) { return static_cast<Engine *>(data)->cancelled.load(); };
    params.abort_callback_user_data = engine;

    std::string hint(env->GetArrayLength(prompt), '\0');
    if (!hint.empty()) {
        env->GetByteArrayRegion(prompt, 0, hint.size(), reinterpret_cast<jbyte *>(hint.data()));
        params.initial_prompt = hint.c_str();
    }
    std::vector<float> samples(env->GetArrayLength(pcm));
    auto *input = env->GetShortArrayElements(pcm, nullptr);
    if (!input) return nullptr;
    for (size_t i = 0; i < samples.size(); ++i) samples[i] = input[i] / 32768.f;
    env->ReleaseShortArrayElements(pcm, input, JNI_ABORT);

    params.language = env->GetStringUTFChars(language, nullptr);
    if (!params.language) return nullptr;
    int status = whisper_full(engine->context, params, samples.data(), samples.size());
    env->ReleaseStringUTFChars(language, params.language);
    if (engine->cancelled.load() || status != 0) return nullptr;

    std::string text;
    for (int i = 0; i < whisper_full_n_segments(engine->context); ++i) {
        text += whisper_full_get_segment_text(engine->context, i);
    }
    auto result = env->NewByteArray(text.size());
    if (result && !text.empty()) {
        env->SetByteArrayRegion(result, 0, text.size(), reinterpret_cast<const jbyte *>(text.data()));
    }
    return result;
}
