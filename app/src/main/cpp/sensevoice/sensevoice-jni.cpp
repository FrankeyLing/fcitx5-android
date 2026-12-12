/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 *
 * The SenseVoice.cpp sources are vendored as a pinned MIT submodule. This
 * wrapper deliberately keeps ggml and SenseVoice C++ types out of the JNI
 * boundary so the Kotlin layer only handles opaque handles and UTF-8 text.
 */

#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include "sense-voice.h"
#include "silero-vad.h"
#include "ggml-backend.h"

namespace {

struct Recognizer {
    sense_voice_context *context = nullptr;
    int threads = 2;
    std::mutex mutex;
};

std::string decodeText(const sense_voice_context &context) {
    if (context.state == nullptr) return {};

    std::string result;
    const auto &ids = context.state->ids;
    // The first four tokens are SenseVoice control/prefix tokens. This mirrors
    // sense_voice_print_output(ctx, false, ...) without capturing stdout.
    for (size_t i = std::min<size_t>(4, ids.size()); i < ids.size(); ++i) {
        const int id = ids[i];
        if (id <= 0 || (i > 0 && ids[i - 1] == id)) continue;
        const auto token = context.vocab.id_to_token.find(id);
        if (token != context.vocab.id_to_token.end()) result += token->second;
    }
    return result;
}

// The upstream CLI defines sense_voice_free in main.cc, which is intentionally
// excluded from the Android core target because it also contains main(). Keep
// the same resource ownership rules here without linking the command-line app.
void destroyContext(sense_voice_context *context) {
    if (context == nullptr) return;
    if (context->model.ctx != nullptr) ggml_free(context->model.ctx);
    if (context->model.buffer != nullptr) ggml_backend_buffer_free(context->model.buffer);
    if (context->vad_model.buffer != nullptr) ggml_backend_buffer_free(context->vad_model.buffer);
    sense_voice_free_state(context->state);
    if (context->model.model != nullptr) {
        delete context->model.model->encoder;
        delete context->model.model;
    }
    delete context->vad_model.model;
    delete context;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_org_fcitx_fcitx5_android_input_voice_SenseVoiceNative_nativeCreate(
        JNIEnv *env, jclass, jstring model_path, jint threads, jstring language, jboolean use_itn) {
    if (model_path == nullptr) return 0;
    const char *model = env->GetStringUTFChars(model_path, nullptr);
    if (model == nullptr) return 0;

    auto recognizer = std::make_unique<Recognizer>();
    recognizer->threads = std::max(1, static_cast<int>(threads));
    auto params = sense_voice_context_default_params();
    params.use_gpu = false;
    params.flash_attn = false;
    params.use_itn = use_itn == JNI_TRUE;
    recognizer->context = sense_voice_small_init_from_file_with_params(model, params);
    env->ReleaseStringUTFChars(model_path, model);
    if (recognizer->context == nullptr) return 0;

    if (language != nullptr) {
        const char *requested = env->GetStringUTFChars(language, nullptr);
        if (requested != nullptr && *requested != '\0') {
            const int language_id = sense_voice_lang_id(requested);
            if (language_id >= 0) recognizer->context->language_id = language_id;
        }
        // The context stores the numeric language id; it does not retain this
        // JNI string, so it is safe to release it after initialization.
        if (requested != nullptr) env->ReleaseStringUTFChars(language, requested);
    }
    return reinterpret_cast<jlong>(recognizer.release());
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_fcitx_fcitx5_android_input_voice_SenseVoiceNative_nativeTranscribe(
        JNIEnv *env, jclass, jlong handle, jshortArray pcm) {
    auto *recognizer = reinterpret_cast<Recognizer *>(handle);
    if (recognizer == nullptr || recognizer->context == nullptr || pcm == nullptr) return nullptr;

    const jsize length = env->GetArrayLength(pcm);
    if (length <= 0) return env->NewStringUTF("");
    std::vector<jshort> samples(static_cast<size_t>(length));
    env->GetShortArrayRegion(pcm, 0, length, samples.data());

    std::vector<double> normalized(samples.size());
    for (size_t i = 0; i < samples.size(); ++i) {
        normalized[i] = static_cast<double>(samples[i]) / 32768.0;
    }

    std::lock_guard<std::mutex> lock(recognizer->mutex);
    auto params = sense_voice_full_default_params(SENSE_VOICE_SAMPLING_GREEDY);
    params.n_threads = recognizer->threads;
    params.language = "auto";
    params.no_timestamps = true;
    params.single_segment = true;
    params.print_progress = false;
    params.print_timestamps = false;
    const int status = sense_voice_full_parallel(
            recognizer->context, params, normalized, static_cast<int>(normalized.size()), 1);
    if (status != 0) return env->NewStringUTF("");
    const std::string text = decodeText(*recognizer->context);
    return env->NewStringUTF(text.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_org_fcitx_fcitx5_android_input_voice_SenseVoiceNative_nativeDestroy(
        JNIEnv *, jclass, jlong handle) {
    auto *recognizer = reinterpret_cast<Recognizer *>(handle);
    if (recognizer == nullptr) return;
    {
        std::lock_guard<std::mutex> lock(recognizer->mutex);
        if (recognizer->context != nullptr) {
            destroyContext(recognizer->context);
            recognizer->context = nullptr;
        }
    }
    delete recognizer;
}
