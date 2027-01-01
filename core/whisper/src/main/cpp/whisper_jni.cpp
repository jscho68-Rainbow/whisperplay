#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <atomic>
#include <cstring>
#include <string>
#include <vector>

#include "whisper.h"

#define LOG_TAG "WhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct CallbackState {
    JNIEnv* env;
    jobject callbackObj;
    jmethodID onProgressMethod;
    jmethodID isCancelledMethod;
    std::atomic<bool> cancelled{false};
};

void whisperProgressCallback(struct whisper_context* /*ctx*/, struct whisper_state* /*state*/, int progress, void* user_data) {
    auto* cb = static_cast<CallbackState*>(user_data);
    if (!cb || !cb->env || !cb->callbackObj || !cb->onProgressMethod) return;

    cb->env->CallVoidMethod(cb->callbackObj, cb->onProgressMethod, static_cast<jint>(progress));
    if (cb->env->ExceptionCheck()) {
        cb->env->ExceptionClear();
    }
}

bool whisperAbortCallback(void* user_data) {
    auto* cb = static_cast<CallbackState*>(user_data);
    if (!cb || !cb->env || !cb->callbackObj || !cb->isCancelledMethod) return false;

    jboolean cancelled = cb->env->CallBooleanMethod(cb->callbackObj, cb->isCancelledMethod);
    if (cb->env->ExceptionCheck()) {
        cb->env->ExceptionClear();
        return true;
    }
    if (cancelled == JNI_TRUE) {
        cb->cancelled.store(true);
        return true;
    }
    return false;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_whisperplay_core_whisper_WhisperNative_initContext(
        JNIEnv* env,
        jobject /*thiz*/,
        jstring modelPathJStr) {
    if (!modelPathJStr) return 0;

    const char* modelPath = env->GetStringUTFChars(modelPathJStr, nullptr);
    if (!modelPath) return 0;

    LOGI("Loading Whisper model from: %s", modelPath);
    struct whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    cparams.flash_attn = true;

    struct whisper_context* ctx = whisper_init_from_file_with_params(modelPath, cparams);
    env->ReleaseStringUTFChars(modelPathJStr, modelPath);

    if (!ctx) {
        LOGE("Failed to initialize Whisper context.");
        return 0;
    }
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT void JNICALL
Java_com_whisperplay_core_whisper_WhisperNative_freeContext(
        JNIEnv* /*env*/,
        jobject /*thiz*/,
        jlong contextPtr) {
    if (contextPtr == 0) return;
    auto* ctx = reinterpret_cast<struct whisper_context*>(contextPtr);
    whisper_free(ctx);
}

JNIEXPORT jint JNICALL
Java_com_whisperplay_core_whisper_WhisperNative_transcribe(
        JNIEnv* env,
        jobject /*thiz*/,
        jlong contextPtr,
        jfloatArray samplesArray,
        jstring languageJStr,
        jstring vadModelPathJStr,
        jint numThreads,
        jobject callbackObj) {
    if (contextPtr == 0 || !samplesArray || !callbackObj) {
        return -1;
    }

    auto* ctx = reinterpret_cast<struct whisper_context*>(contextPtr);
    jsize sampleCount = env->GetArrayLength(samplesArray);
    if (sampleCount <= 0) {
        return 0;
    }

    jfloat* samplesPtr = env->GetFloatArrayElements(samplesArray, nullptr);
    if (!samplesPtr) {
        return -2;
    }

    std::string language = "auto";
    if (languageJStr) {
        const char* langChars = env->GetStringUTFChars(languageJStr, nullptr);
        if (langChars) {
            language = langChars;
            env->ReleaseStringUTFChars(languageJStr, langChars);
        }
    }

    std::string vadModelPath;
    if (vadModelPathJStr) {
        const char* vadChars = env->GetStringUTFChars(vadModelPathJStr, nullptr);
        if (vadChars) {
            vadModelPath = vadChars;
            env->ReleaseStringUTFChars(vadModelPathJStr, vadChars);
        }
    }

    jclass callbackClass = env->GetObjectClass(callbackObj);
    jmethodID onProgressMethod = env->GetMethodID(callbackClass, "onProgress", "(I)V");
    jmethodID onSegmentMethod = env->GetMethodID(callbackClass, "onSegment", "(JJ[B)V");
    jmethodID isCancelledMethod = env->GetMethodID(callbackClass, "isCancelled", "()Z");

    CallbackState cbState{
            .env = env,
            .callbackObj = callbackObj,
            .onProgressMethod = onProgressMethod,
            .isCancelledMethod = isCancelledMethod,
    };

    struct whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = std::max(1, static_cast<int>(numThreads));
    params.translate = false;
    params.print_realtime = false;
    params.print_progress = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.no_timestamps = false;
    params.single_segment = false;
    params.no_context = true;
    params.max_len = 0;
    params.greedy.best_of = 1;
    // Single-pass greedy decoding avoids 3-6x fallback retries on BGM/silence stretches
    params.temperature_inc = 0.0f;
    params.no_speech_thold = 0.6f;

    if (language.empty() || language == "auto") {
        params.language = "auto";
        params.detect_language = false;
    } else {
        params.language = language.c_str();
        params.detect_language = false;
    }

    // Enable built-in Silero VAD when model path is available to skip BGM/silence segments
    if (!vadModelPath.empty()) {
        params.vad = true;
        params.vad_model_path = vadModelPath.c_str();
        params.vad_params = whisper_vad_default_params();
        params.vad_params.threshold = 0.5f;
        params.vad_params.min_speech_duration_ms = 250;
        params.vad_params.min_silence_duration_ms = 300;
        params.vad_params.max_speech_duration_s = 15.0f;
        params.vad_params.speech_pad_ms = 120;
    } else {
        params.vad = false;
    }

    params.progress_callback = whisperProgressCallback;
    params.progress_callback_user_data = &cbState;
    params.abort_callback = whisperAbortCallback;
    params.abort_callback_user_data = &cbState;

    LOGI("Running whisper_full: samples=%d, lang=%s, threads=%d, vad=%d",
         sampleCount, language.c_str(), params.n_threads, params.vad ? 1 : 0);
    int resultCode = whisper_full(ctx, params, samplesPtr, static_cast<int>(sampleCount));
    env->ReleaseFloatArrayElements(samplesArray, samplesPtr, JNI_ABORT);

    if (cbState.cancelled.load()) {
        LOGI("Transcription cancelled by caller.");
        return -100;
    }

    if (resultCode != 0) {
        LOGE("whisper_full failed with code %d", resultCode);
        return resultCode;
    }

    int segmentCount = whisper_full_n_segments(ctx);
    for (int i = 0; i < segmentCount; ++i) {
        int64_t t0 = whisper_full_get_segment_t0(ctx, i) * 10; // centiseconds -> ms
        int64_t t1 = whisper_full_get_segment_t1(ctx, i) * 10;
        const char* rawText = whisper_full_get_segment_text(ctx, i);
        if (!rawText) continue;

        size_t len = std::strlen(rawText);
        if (len == 0) continue;

        jbyteArray utf8Bytes = env->NewByteArray(static_cast<jsize>(len));
        if (!utf8Bytes) continue;
        env->SetByteArrayRegion(utf8Bytes, 0, static_cast<jsize>(len), reinterpret_cast<const jbyte*>(rawText));

        env->CallVoidMethod(
                callbackObj,
                onSegmentMethod,
                static_cast<jlong>(t0),
                static_cast<jlong>(t1),
                utf8Bytes);
        env->DeleteLocalRef(utf8Bytes);

        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            break;
        }
    }

    env->DeleteLocalRef(callbackClass);
    return 0;
}

} // extern "C"
