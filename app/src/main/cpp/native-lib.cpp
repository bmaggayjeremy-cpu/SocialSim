#include <jni.h>
#include <android/log.h>

#include "llama.h"

#include <algorithm>
#include <cstdint>
#include <exception>
#include <limits>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#define LOG_TAG "SocialSimLlama"

#define LOG_ERROR(...) \
    __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define LOG_INFO(...) \
    __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {

struct ModelState {
    llama_model* model = nullptr;
    llama_context* context = nullptr;
    llama_sampler* sampler = nullptr;
    const llama_vocab* vocab = nullptr;

    std::mutex generationMutex;

    ~ModelState() {
        if (sampler != nullptr) {
            llama_sampler_free(sampler);
        }

        if (context != nullptr) {
            llama_free(context);
        }

        if (model != nullptr) {
            llama_model_free(model);
        }
    }
};

std::once_flag backendInitialization;

void initializeBackend() {
    std::call_once(
        backendInitialization,
        []() {
            llama_backend_init();
        }
    );
}

ModelState* getModelState(jlong handle) {
    if (handle == 0) {
        return nullptr;
    }

    return reinterpret_cast<ModelState*>(
        static_cast<intptr_t>(handle)
    );
}

std::string tokenToText(
    const llama_vocab* vocab,
    llama_token token
) {
    std::vector<char> buffer(256);

    int32_t length = llama_token_to_piece(
        vocab,
        token,
        buffer.data(),
        static_cast<int32_t>(buffer.size()),
        0,
        true
    );

    if (length < 0) {
        buffer.resize(static_cast<size_t>(-length));

        length = llama_token_to_piece(
            vocab,
            token,
            buffer.data(),
            static_cast<int32_t>(buffer.size()),
            0,
            true
        );
    }

    if (length <= 0) {
        return {};
    }

    return std::string(
        buffer.data(),
        static_cast<size_t>(length)
    );
}

jstring makeJavaString(
    JNIEnv* env,
    const std::string& value
) {
    return env->NewStringUTF(value.c_str());
}

} // namespace


extern "C"
JNIEXPORT jlong JNICALL
Java_com_socialsim_app_ai_runtime_LlamaCppBridge_nativeLoadModel(
    JNIEnv* env,
    jobject,
    jstring modelPath,
    jint contextSize,
    jint threadCount
) {
    if (
        modelPath == nullptr ||
        contextSize <= 0 ||
        threadCount <= 0
    ) {
        LOG_ERROR("Invalid model loading arguments.");
        return 0;
    }

    const char* pathChars =
        env->GetStringUTFChars(modelPath, nullptr);

    if (pathChars == nullptr) {
        LOG_ERROR("Could not read model path.");
        return 0;
    }

    const std::string path(pathChars);

    env->ReleaseStringUTFChars(modelPath, pathChars);

    if (path.empty()) {
        LOG_ERROR("Model path is empty.");
        return 0;
    }

    try {
        initializeBackend();

        auto state = std::make_unique<ModelState>();

        llama_model_params modelParams =
            llama_model_default_params();

        modelParams.n_gpu_layers = 0;

        state->model = llama_model_load_from_file(
            path.c_str(),
            modelParams
        );

        if (state->model == nullptr) {
            LOG_ERROR("Could not load GGUF model.");
            return 0;
        }

        state->vocab =
            llama_model_get_vocab(state->model);

        if (state->vocab == nullptr) {
            LOG_ERROR("Could not read model vocabulary.");
            return 0;
        }

        llama_context_params contextParams =
            llama_context_default_params();

        contextParams.n_ctx =
            static_cast<uint32_t>(contextSize);

        contextParams.n_threads =
            static_cast<int32_t>(threadCount);

        contextParams.n_threads_batch =
            static_cast<int32_t>(threadCount);

        state->context = llama_init_from_model(
            state->model,
            contextParams
        );

        if (state->context == nullptr) {
            LOG_ERROR("Could not create llama context.");
            return 0;
        }

        state->sampler = llama_sampler_chain_init(
            llama_sampler_chain_default_params()
        );

        if (state->sampler == nullptr) {
            LOG_ERROR("Could not create sampler.");
            return 0;
        }

        llama_sampler_chain_add(
            state->sampler,
            llama_sampler_init_greedy()
        );

        ModelState* handle = state.release();

        LOG_INFO("Model loaded successfully.");

        return static_cast<jlong>(
            reinterpret_cast<intptr_t>(handle)
        );

    } catch (const std::exception& error) {
        LOG_ERROR(
            "Model loading exception: %s",
            error.what()
        );
        return 0;

    } catch (...) {
        LOG_ERROR("Unknown model loading failure.");
        return 0;
    }
}


extern "C"
JNIEXPORT jstring JNICALL
Java_com_socialsim_app_ai_runtime_LlamaCppBridge_nativeGenerate(
    JNIEnv* env,
    jobject,
    jlong modelHandle,
    jstring prompt,
    jint maxTokens
) {
    ModelState* state = getModelState(modelHandle);

    if (
        state == nullptr ||
        prompt == nullptr ||
        maxTokens <= 0
    ) {
        LOG_ERROR("Invalid generation arguments.");
        return makeJavaString(env, "");
    }

    const char* promptChars =
        env->GetStringUTFChars(prompt, nullptr);

    if (promptChars == nullptr) {
        return makeJavaString(env, "");
    }

    const std::string promptText(promptChars);

    env->ReleaseStringUTFChars(prompt, promptChars);

    if (promptText.empty()) {
        return makeJavaString(env, "");
    }

    std::lock_guard<std::mutex> lock(
        state->generationMutex
    );

    try {
        if (
            promptText.size() >
            static_cast<size_t>(
                std::numeric_limits<int32_t>::max()
            )
        ) {
            LOG_ERROR("Prompt is too large.");
            return makeJavaString(env, "");
        }

        const int32_t promptLength =
            static_cast<int32_t>(promptText.size());

        const int32_t requiredTokens = -llama_tokenize(
            state->vocab,
            promptText.c_str(),
            promptLength,
            nullptr,
            0,
            true,
            true
        );

        if (requiredTokens <= 0) {
            LOG_ERROR("Could not tokenize prompt.");
            return makeJavaString(env, "");
        }

        std::vector<llama_token> promptTokens(
            static_cast<size_t>(requiredTokens)
        );

        const int32_t actualTokens = llama_tokenize(
            state->vocab,
            promptText.c_str(),
            promptLength,
            promptTokens.data(),
            requiredTokens,
            true,
            true
        );

        if (actualTokens <= 0) {
            LOG_ERROR("Prompt tokenization failed.");
            return makeJavaString(env, "");
        }

        promptTokens.resize(
            static_cast<size_t>(actualTokens)
        );

        const uint32_t contextCapacity =
            llama_n_ctx(state->context);

        if (
            promptTokens.size() >=
            static_cast<size_t>(contextCapacity)
        ) {
            LOG_ERROR("Prompt exceeds available context.");
            return makeJavaString(env, "");
        }

        // Start a fresh conversation for this generation.
        llama_memory_clear(
            llama_get_memory(state->context),
            true
        );

        llama_sampler_reset(state->sampler);

        // Standard public llama.h batch API.
        // The batch tracks token positions automatically.
        llama_batch promptBatch = llama_batch_get_one(
            promptTokens.data(),
            actualTokens
        );

        if (
            llama_decode(
                state->context,
                promptBatch
            ) != 0
        ) {
            LOG_ERROR("Prompt evaluation failed.");
            return makeJavaString(env, "");
        }

        const uint32_t remainingContext =
            contextCapacity -
            static_cast<uint32_t>(actualTokens);

        const int32_t safeTokenLimit =
            static_cast<int32_t>(
                std::min(
                    static_cast<uint32_t>(maxTokens),
                    remainingContext
                )
            );

        std::string output;

        for (
            int32_t generated = 0;
            generated < safeTokenLimit;
            ++generated
        ) {
            const llama_token token =
                llama_sampler_sample(
                    state->sampler,
                    state->context,
                    -1
                );

            if (
                llama_vocab_is_eog(
                    state->vocab,
                    token
                )
            ) {
                break;
            }

            output += tokenToText(
                state->vocab,
                token
            );

            if (generated + 1 >= safeTokenLimit) {
                break;
            }

            // Evaluate the generated token to obtain
            // logits for the next generation step.
            llama_batch nextBatch = llama_batch_get_one(
                const_cast<llama_token*>(&token),
                1
            );

            if (
                llama_decode(
                    state->context,
                    nextBatch
                ) != 0
            ) {
                LOG_ERROR("Token evaluation failed.");
                break;
            }
        }

        return makeJavaString(env, output);

    } catch (const std::exception& error) {
        LOG_ERROR(
            "Generation exception: %s",
            error.what()
        );
        return makeJavaString(env, "");

    } catch (...) {
        LOG_ERROR("Unknown generation failure.");
        return makeJavaString(env, "");
    }
}


extern "C"
JNIEXPORT void JNICALL
Java_com_socialsim_app_ai_runtime_LlamaCppBridge_nativeUnloadModel(
    JNIEnv*,
    jobject,
    jlong modelHandle
) {
    ModelState* state = getModelState(modelHandle);

    if (state == nullptr) {
        return;
    }

    LOG_INFO("Unloading model.");

    {
        std::lock_guard<std::mutex> lock(
            state->generationMutex
        );

        delete state;
    }

    LOG_INFO("Model unloaded.");
}
