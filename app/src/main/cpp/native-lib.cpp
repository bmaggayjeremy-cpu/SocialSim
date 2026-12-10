#include <jni.h>
#include <android/log.h>
#include "llama.h"
#include <algorithm>
#include <cctype>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <exception>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>
#include <ctime>
#include <time.h>
#include <sys/auxv.h>
#if defined(__aarch64__)
#include <asm/hwcap.h>
#ifndef HWCAP_FPHP
#define HWCAP_FPHP (1UL << 9)
#endif
#ifndef HWCAP_ASIMDHP
#define HWCAP_ASIMDHP (1UL << 10)
#endif
#ifndef HWCAP_ASIMDDP
#define HWCAP_ASIMDDP (1UL << 20)
#endif
#endif

#define LOG_TAG "SocialSimLlama"
#define LOG_ERROR(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOG_INFO(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {
constexpr int64_t GENERATION_TIMEOUT_MS = 90000;
constexpr uint32_t MAX_CONTEXT_SIZE = 2048;
constexpr uint32_t MAX_LOGICAL_BATCH = 512;
constexpr uint32_t MAX_PHYSICAL_BATCH = 256;
constexpr int32_t MAX_NATIVE_THREADS = 4;

enum class Stage { TOKENIZING, PROMPT_DECODE, SAMPLING, TOKEN_LOOP, TIMED_OUT, COMPLETE, ERROR };
const char* stageName(Stage s) {
    switch (s) {
        case Stage::TOKENIZING: return "TOKENIZING";
        case Stage::PROMPT_DECODE: return "PROMPT_DECODE";
        case Stage::SAMPLING: return "SAMPLING";
        case Stage::TOKEN_LOOP: return "TOKEN_LOOP";
        case Stage::TIMED_OUT: return "TIMED_OUT";
        case Stage::COMPLETE: return "COMPLETE";
        default: return "ERROR";
    }
}
int64_t nowNanos() {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(
        std::chrono::steady_clock::now().time_since_epoch()).count();
}
struct NativeProgressSink;
struct ModelState {
    llama_model* model = nullptr;
    llama_context* context = nullptr;
    llama_sampler* sampler = nullptr;
    const llama_vocab* vocab = nullptr;
    std::string chatTemplate;
    bool isQwen3 = false;
    bool isLfm3 = false;
    std::mutex generationMutex;
    std::atomic<int64_t> deadlineNanos{0};
    std::atomic<bool> abortCallbackFired{false};
    std::atomic<bool> preemptRequested{false};
    std::atomic<uint64_t> abortCallbackCalls{0};
    std::atomic<int64_t> decodeStartNanos{0};
    std::atomic<int64_t> decodeStartCpuNanos{0};
    std::atomic<int64_t> lastProgressPublishNanos{0};
    std::atomic<NativeProgressSink*> progressSink{nullptr};
    std::atomic<bool> closing{false};
    ~ModelState() {
        if (sampler) llama_sampler_free(sampler);
        if (context) llama_free(context);
        if (model) llama_model_free(model);
    }
};
std::once_flag backendInit;
std::mutex registryMutex;
std::unordered_map<jlong, std::shared_ptr<ModelState>> registry;
std::atomic<jlong> nextHandle{1};

void initializeBackend() { std::call_once(backendInit, [] { llama_backend_init(); }); }
struct NativeProgressSink {
    JavaVM* vm = nullptr;
    jclass bridgeClass = nullptr;
    jmethodID progressMethod = nullptr;
    explicit NativeProgressSink(JNIEnv* env) {
        env->GetJavaVM(&vm);
        jclass local = env->FindClass("com/socialsim/app/ai/runtime/LlamaCppBridge");
        if (local) {
            bridgeClass = static_cast<jclass>(env->NewGlobalRef(local));
            env->DeleteLocalRef(local);
            progressMethod = env->GetStaticMethodID(bridgeClass, "onNativeProgress", "(Ljava/lang/String;)V");
        }
    }
    ~NativeProgressSink() {
        if (!vm || !bridgeClass) return;
        JNIEnv* env = nullptr;
        bool attached = false;
        if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
            if (vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
            attached = true;
        }
        env->DeleteGlobalRef(bridgeClass);
        if (attached) vm->DetachCurrentThread();
    }
    void publish(const std::string& message) const {
        if (!vm || !bridgeClass || !progressMethod) return;
        JNIEnv* env = nullptr;
        bool attached = false;
        if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
            if (vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
            attached = true;
        }
        jstring value = env->NewStringUTF(message.c_str());
        if (value) {
            env->CallStaticVoidMethod(bridgeClass, progressMethod, value);
            env->DeleteLocalRef(value);
        }
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (attached) vm->DetachCurrentThread();
    }
};
bool modelLoadProgress(float progress, void* data) {
    auto* sink = static_cast<NativeProgressSink*>(data);
    if (sink) {
        const int percent = static_cast<int>(std::max(0.0f, std::min(1.0f, progress)) * 100.0f);
        sink->publish("LOADING_MODEL " + std::to_string(percent) + "%");
    }
    return true;
}
int64_t threadCpuNanos() {
    timespec ts{};
    if (clock_gettime(CLOCK_THREAD_CPUTIME_ID, &ts) != 0) return 0;
    return static_cast<int64_t>(ts.tv_sec) * 1000000000LL + ts.tv_nsec;
}
bool abortOnDeadline(void* data) {
    auto* state = static_cast<ModelState*>(data);
    if (!state) return true;
    const uint64_t calls = state->abortCallbackCalls.fetch_add(1, std::memory_order_relaxed) + 1;
    const int64_t now = nowNanos();
    int64_t last = state->lastProgressPublishNanos.load(std::memory_order_relaxed);
    if (now - last >= 1000000000LL &&
        state->lastProgressPublishNanos.compare_exchange_strong(last, now, std::memory_order_relaxed)) {
        auto* sink = state->progressSink.load(std::memory_order_acquire);
        if (sink) {
            const int64_t startWall = state->decodeStartNanos.load(std::memory_order_relaxed);
            const int64_t startCpu = state->decodeStartCpuNanos.load(std::memory_order_relaxed);
            const int64_t cpuNow = threadCpuNanos();
            const double wallSeconds = startWall > 0 ? (now - startWall) / 1.0e9 : 0.0;
            const double cpuSeconds = startCpu > 0 && cpuNow >= startCpu ? (cpuNow - startCpu) / 1.0e9 : 0.0;
            sink->publish("DECODE_PROGRESS calls=" + std::to_string(calls) +
                " wall=" + std::to_string(wallSeconds) + "s cpu=" +
                std::to_string(cpuSeconds) + "s");
        }
    }
    const int64_t deadline = state->deadlineNanos.load(std::memory_order_relaxed);
    const bool expired = deadline > 0 && now >= deadline;
    const bool preempted = state->preemptRequested.load(std::memory_order_relaxed);
    if (expired || preempted) state->abortCallbackFired.store(true, std::memory_order_relaxed);
    return expired || preempted;
}
std::shared_ptr<ModelState> findModel(jlong handle) {
    std::lock_guard<std::mutex> lock(registryMutex);
    auto it = registry.find(handle);
    return it == registry.end() ? nullptr : it->second;
}
std::string tokenText(const llama_vocab* vocab, llama_token token) {
    std::vector<char> buffer(256);
    int32_t n = llama_token_to_piece(vocab, token, buffer.data(),
        static_cast<int32_t>(buffer.size()), 0, true);
    if (n < 0) {
        buffer.resize(static_cast<size_t>(-n));
        n = llama_token_to_piece(vocab, token, buffer.data(),
            static_cast<int32_t>(buffer.size()), 0, true);
    }
    return n > 0 ? std::string(buffer.data(), static_cast<size_t>(n)) : std::string();
}
std::string stripThinkingBlocks(const std::string& input) {
    std::string output;
    size_t cursor = 0;
    while (cursor < input.size()) {
        const size_t open = input.find("<think>", cursor);
        if (open == std::string::npos) {
            output.append(input, cursor, std::string::npos);
            break;
        }
        output.append(input, cursor, open - cursor);
        const size_t close = input.find("</think>", open + 7);
        if (close == std::string::npos) {
            // An unfinished reasoning block is never exposed as a character reply.
            break;
        }
        cursor = close + 8;
    }

    const size_t first = output.find_first_not_of(" \t\r\n");
    if (first == std::string::npos) return {};
    const size_t last = output.find_last_not_of(" \t\r\n");
    return output.substr(first, last - first + 1);
}

std::string escapeJson(const std::string& value) {
    std::string out;
    for (unsigned char c : value) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    const char hex[] = "0123456789abcdef";
                    out += "\\u00"; out += hex[c >> 4]; out += hex[c & 15];
                } else out += static_cast<char>(c);
        }
    }
    return out;
}
jstring javaString(JNIEnv* env, const std::string& s) { return env->NewStringUTF(s.c_str()); }
jstring resultJson(JNIEnv* env, bool ok, bool timeout, const char* stage,
                   const std::string& message, const std::string& output) {
    return javaString(env, std::string("{\"success\":") + (ok ? "true" : "false") +
        ",\"timedOut\":" + (timeout ? "true" : "false") +
        ",\"stage\":\"" + escapeJson(stage ? stage : "ERROR") +
        "\",\"message\":\"" + escapeJson(message) +
        "\",\"output\":\"" + escapeJson(output) + "\"}");
}

// Explicitly populate batch positions, sequence IDs, and logits.
struct ScopedLlamaBatch {
    llama_batch batch;
    explicit ScopedLlamaBatch(int32_t capacity) : batch(llama_batch_init(capacity, 0, 1)) {}
    ~ScopedLlamaBatch() { llama_batch_free(batch); }
    bool valid(int32_t capacity) const {
        if (!batch.token || !batch.pos || !batch.n_seq_id || !batch.seq_id || !batch.logits) return false;
        for (int32_t i = 0; i < capacity; ++i) if (!batch.seq_id[i]) return false;
        return true;
    }
};

int32_t decodeTokenBatch(llama_context* context, const llama_token* tokens,
                         int32_t tokenCount, llama_pos firstPosition,
                         bool outputFinalLogits, const char* stageName) {
    if (!context || !tokens || tokenCount <= 0) return -1;
    ScopedLlamaBatch ownedBatch(tokenCount);
    if (!ownedBatch.valid(tokenCount)) {
        LOG_ERROR("Could not allocate llama_batch metadata.");
        return -1;
    }
    llama_batch& batch = ownedBatch.batch;
    batch.n_tokens = tokenCount;
    for (int32_t i = 0; i < tokenCount; ++i) {
        batch.token[i] = tokens[i];
        batch.pos[i] = firstPosition + i;
        batch.n_seq_id[i] = 1;
        batch.seq_id[i][0] = 0;
        batch.logits[i] = (outputFinalLogits && i == tokenCount - 1) ? 1 : 0;
    }
    const auto decodeStarted = std::chrono::steady_clock::now();
    LOG_INFO("STAGE=%s BEFORE llama_decode tokens=%d first_position=%d",
        stageName, tokenCount, static_cast<int>(firstPosition));
    const int32_t decodeResult = llama_decode(context, batch);
    const auto decodeElapsed = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - decodeStarted).count();
    LOG_INFO("STAGE=%s AFTER llama_decode result=%d elapsed_ms=%lld",
        stageName, decodeResult, static_cast<long long>(decodeElapsed));
    return decodeResult;
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_socialsim_app_ai_runtime_LlamaCppBridge_nativeLoadModel(
    JNIEnv* env, jobject, jstring modelPath, jint contextSize, jint threadCount) {
    if (!modelPath || contextSize < 128 || contextSize > static_cast<jint>(MAX_CONTEXT_SIZE) || threadCount <= 0) {
        LOG_ERROR("Invalid load args: context=%d threads=%d", contextSize, threadCount);
        return 0;
    }
    const char* chars = env->GetStringUTFChars(modelPath, nullptr);
    if (!chars) return 0;
    const std::string path(chars);
    env->ReleaseStringUTFChars(modelPath, chars);
    if (path.empty()) return 0;
    try {
        NativeProgressSink progress(env);
        const unsigned long hwcap = getauxval(AT_HWCAP);
#if defined(__aarch64__)
        const bool hasDotprod = (hwcap & HWCAP_ASIMDDP) != 0;
        const bool hasFp16 = (hwcap & (HWCAP_ASIMDHP | HWCAP_FPHP)) ==
            (HWCAP_ASIMDHP | HWCAP_FPHP);
#else
        const bool hasDotprod = false;
        const bool hasFp16 = false;
#endif
        if (!hasDotprod || !hasFp16) {
            const std::string reason = "CPU_FEATURE_ERROR dotprod=" +
                std::string(hasDotprod ? "yes" : "no") + " fp16=" +
                (hasFp16 ? "yes" : "no") +
                " required=dotprod+fp16; model not loaded";
            progress.publish(reason);
            LOG_ERROR("%s", reason.c_str());
            return 0;
        }
        initializeBackend();
        LOG_INFO("llama.cpp system info: %s", llama_print_system_info());
        progress.publish("OPENING_GGUF");
        auto state = std::make_shared<ModelState>();
        llama_model_params mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        mp.progress_callback = modelLoadProgress;
        mp.progress_callback_user_data = &progress;
        const int32_t effectiveThreads = std::max(1, std::min(MAX_NATIVE_THREADS, static_cast<int32_t>(threadCount)));
#if defined(__OPTIMIZE__) && defined(NDEBUG)
        const char* optimizedBuild = "yes";
#else
        const char* optimizedBuild = "no";
#endif
        const char* mmapMode = (mp.load_mode == LLAMA_LOAD_MODE_MMAP ||
            mp.load_mode == LLAMA_LOAD_MODE_MMAP_MLOCK) ? "yes" :
            (mp.load_mode == LLAMA_LOAD_MODE_NONE ? "no" : "auto");
        progress.publish(std::string("NATIVE optimized=") + optimizedBuild +
            " dotprod=" + (hasDotprod ? "yes" : "no") +
            " fp16=" + (hasFp16 ? "yes" : "no") +
            " threads=" + std::to_string(effectiveThreads) +
            " mmap=" + mmapMode);
        state->model = llama_model_load_from_file(path.c_str(), mp);
        if (!state->model) { LOG_ERROR("Could not load GGUF model."); return 0; }
        state->vocab = llama_model_get_vocab(state->model);
        if (!state->vocab) { LOG_ERROR("Model vocabulary is unavailable."); return 0; }

        const char* embeddedTemplate = llama_model_chat_template(state->model, nullptr);
        if (!embeddedTemplate || !*embeddedTemplate) {
            LOG_ERROR("The selected GGUF does not contain an embedded chat template.");
            progress.publish("CHAT_TEMPLATE_ERROR missing embedded tokenizer.chat_template");
            return 0;
        }
        state->chatTemplate = embeddedTemplate;

        char architectureBuffer[128] = {};
        char modelNameBuffer[256] = {};
        char descriptionBuffer[512] = {};
        llama_model_meta_val_str(state->model, "general.architecture",
            architectureBuffer, sizeof(architectureBuffer));
        llama_model_meta_val_str(state->model, "general.name",
            modelNameBuffer, sizeof(modelNameBuffer));
        llama_model_desc(state->model, descriptionBuffer, sizeof(descriptionBuffer));
        std::string modelIdentity = std::string(architectureBuffer) + " " +
            modelNameBuffer + " " + descriptionBuffer;
        std::transform(modelIdentity.begin(), modelIdentity.end(), modelIdentity.begin(),
            [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
        state->isQwen3 = modelIdentity.find("qwen3") != std::string::npos;
        const bool isLiquidModel = modelIdentity.find("lfm") != std::string::npos;
        state->isLfm3 = isLiquidModel &&
            (modelIdentity.find("lfm3") != std::string::npos ||
             state->chatTemplate.find("enable_thinking") != std::string::npos);
        const bool chatMlTemplate =
            state->chatTemplate.find("<|im_start|>") != std::string::npos;
        progress.publish(std::string("CHAT_TEMPLATE source=GGUF family=") +
            (chatMlTemplate ? "ChatML" : "model-native") +
            " qwen3_no_think=" + (state->isQwen3 ? "yes" : "no"));

        progress.publish("INIT_CONTEXT n_ctx=" + std::to_string(std::min<uint32_t>(static_cast<uint32_t>(contextSize), MAX_CONTEXT_SIZE)));
        // Standard llama.cpp CPU defaults; no flash-attention or KV quantization overrides.
        llama_context_params cp = llama_context_default_params();
        cp.n_ctx = std::min<uint32_t>(static_cast<uint32_t>(contextSize), MAX_CONTEXT_SIZE);
        cp.n_batch = std::min(cp.n_ctx, MAX_LOGICAL_BATCH);
        cp.n_ubatch = std::min(cp.n_batch, MAX_PHYSICAL_BATCH);
        cp.n_threads = effectiveThreads;
        cp.n_threads_batch = cp.n_threads;
        if (!cp.n_ctx || !cp.n_batch || !cp.n_ubatch ||
            cp.n_ubatch > cp.n_batch || cp.n_batch > cp.n_ctx ||
            cp.n_threads <= 0 || cp.n_threads_batch <= 0) {
            LOG_ERROR("Invalid llama context/batch/thread configuration.");
            return 0;
        }
        state->context = llama_init_from_model(state->model, cp);
        if (!state->context) { LOG_ERROR("Could not create llama context."); return 0; }
        llama_set_abort_callback(state->context, abortOnDeadline, state.get());
        progress.publish("INIT_CONTEXT_COMPLETE");
        if (!llama_n_ctx(state->context) || !llama_n_batch(state->context) ||
            !llama_n_ubatch(state->context)) {
            LOG_ERROR("llama.cpp returned invalid effective context/batch sizes.");
            return 0;
        }
        state->sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
        if (!state->sampler) { LOG_ERROR("Could not create sampler chain."); return 0; }
        llama_sampler* penalties = llama_sampler_init_penalties(
            llama_vocab_n_tokens(state->vocab), 64, 1.10f, 0.0f, 0.0f);
        if (!penalties) { LOG_ERROR("Could not initialize repetition penalty sampler."); return 0; }
        llama_sampler_chain_add(state->sampler, penalties);
        llama_sampler* topP = llama_sampler_init_top_p(0.90f, 1);
        if (!topP) { LOG_ERROR("Could not initialize top-p sampler."); return 0; }
        llama_sampler_chain_add(state->sampler, topP);
        llama_sampler* temperature = llama_sampler_init_temp(0.70f);
        if (!temperature) { LOG_ERROR("Could not initialize temperature sampler."); return 0; }
        llama_sampler_chain_add(state->sampler, temperature);
        llama_sampler* distribution = llama_sampler_init_dist(LLAMA_DEFAULT_SEED);
        if (!distribution) { LOG_ERROR("Could not initialize distribution sampler."); return 0; }
        llama_sampler_chain_add(state->sampler, distribution);
        progress.publish("SAMPLING_CONFIG temperature=0.70 top_p=0.90 repeat_penalty=1.10 penalty_last_n=64");

        const jlong handle = nextHandle.fetch_add(1);
        { std::lock_guard<std::mutex> lock(registryMutex); registry.emplace(handle, state); }
        progress.publish("MODEL_READY ctx=" + std::to_string(llama_n_ctx(state->context)) + " batch=" + std::to_string(llama_n_batch(state->context)) + " threads=" + std::to_string(cp.n_threads));
        LOG_INFO("Loaded model: ctx=%u batch=%u ubatch=%u threads=%d",
            llama_n_ctx(state->context), llama_n_batch(state->context),
            llama_n_ubatch(state->context), cp.n_threads);
        return handle;
    } catch (const std::exception& e) {
        LOG_ERROR("Model loading exception: %s", e.what()); return 0;
    } catch (...) { LOG_ERROR("Unknown model loading failure."); return 0; }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_socialsim_app_ai_runtime_LlamaCppBridge_nativeGenerate(
    JNIEnv* env, jobject, jlong handle, jstring prompt, jint maxTokens) {
    auto state = findModel(handle);
    if (!state || !prompt || maxTokens <= 0)
        return resultJson(env, false, false, "VALIDATION", "Invalid model handle, prompt, or token limit.", "");
    const char* chars = env->GetStringUTFChars(prompt, nullptr);
    if (!chars) return resultJson(env, false, false, "TOKENIZING", "Could not read prompt from Java.", "");
    const std::string text(chars);
    env->ReleaseStringUTFChars(prompt, chars);
    NativeProgressSink progress(env);
    if (text.empty()) return resultJson(env, false, false, "TOKENIZING", "Prompt is empty.", "");

    std::lock_guard<std::mutex> lock(state->generationMutex);
    if (state->closing.load())
        return resultJson(env, false, false, "VALIDATION", "Model is unloading.", "");
    const int64_t deadline = nowNanos() + GENERATION_TIMEOUT_MS * 1000000LL;
    state->abortCallbackFired.store(false, std::memory_order_relaxed);
    state->abortCallbackCalls.store(0, std::memory_order_relaxed);
    state->deadlineNanos.store(deadline, std::memory_order_relaxed);
    struct ResetDeadline {
        ModelState* state;
        ~ResetDeadline() {
            state->progressSink.store(nullptr, std::memory_order_release);
            state->deadlineNanos.store(0, std::memory_order_relaxed);
            state->preemptRequested.store(false, std::memory_order_relaxed);
        }
    } reset{state.get()};

    int32_t promptTokenCount = 0;
    int32_t generatedTokenCount = 0;
    int64_t promptElapsedMs = 0;
    int64_t generatedElapsedMs = 0;
    auto promptStarted = std::chrono::steady_clock::time_point{};
    auto generatedStarted = std::chrono::steady_clock::time_point{};
    bool promptTimerStarted = false;
    bool generatedTimerStarted = false;
    auto timingSummary = [&]() {
        const int64_t pms = promptTimerStarted
            ? std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - promptStarted).count()
            : promptElapsedMs;
        const int64_t gms = generatedTimerStarted
            ? std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - generatedStarted).count()
            : generatedElapsedMs;
        const double tps = gms > 0 ? generatedTokenCount * 1000.0 / gms : 0.0;
        return "prompt_tokens=" + std::to_string(promptTokenCount) +
            " prompt_ms=" + std::to_string(pms) +
            " generated_tokens=" + std::to_string(generatedTokenCount) +
            " generated_ms=" + std::to_string(gms) +
            " tokens_per_sec=" + std::to_string(tps) +
            " abort_calls=" + std::to_string(state->abortCallbackCalls.load(std::memory_order_relaxed));
    };

    Stage stage = Stage::TOKENIZING;
    auto expired = [&] { return nowNanos() >= deadline; };
    auto preempted = [&] {
        return state->preemptRequested.load(std::memory_order_relaxed);
    };
    auto fail = [&](const std::string& msg, bool timeout = false) {
        stage = timeout ? Stage::TIMED_OUT : Stage::ERROR;
        if (timeout) progress.publish("TIMED_OUT " + msg);
        const std::string detailed = msg + " | " + timingSummary();
        LOG_ERROR("Generation %s: %s", stageName(stage), detailed.c_str());
        return resultJson(env, false, timeout, stageName(stage), detailed, "");
    };
    auto preemptionFailure = [&] {
        progress.publish("PREEMPTED_BY_HIGH_PRIORITY");
        return fail("Native generation preempted by a higher-priority foreground request.", false);
    };
    try {
        progress.publish("CHAT_FORMATTING");
        const std::string systemMessage =
            "You are the SocialSim character described in the user's context. " 
            "Reply naturally and directly as that character. Do not continue or reproduce the prompt.";
        std::string userMessage = text;
        if (state->isQwen3) {
            userMessage += "\n\n/no_think";
        }
        const llama_chat_message messages[] = {
            {"system", systemMessage.c_str()},
            {"user", userMessage.c_str()}
        };
        std::string effectiveChatTemplate = state->chatTemplate;
        bool qwen3ThinkingDisabled = false;
        if (state->isQwen3 &&
            effectiveChatTemplate.find("enable_thinking") != std::string::npos) {
            // Disable Qwen3 template reasoning by default as well as sending
            // /no_think in the user message. The C API has no template kwargs.
            size_t defaultPosition = 0;
            while ((defaultPosition = effectiveChatTemplate.find("default(true)", defaultPosition)) != std::string::npos) {
                effectiveChatTemplate.replace(defaultPosition, 13, "default(false)");
                defaultPosition += 14;
            }
            qwen3ThinkingDisabled = true;
        }
        bool lfm3ThinkingDisabled = false;
        if (state->isLfm3) {
            // Liquid AI's LFM3 template supports enable_thinking; llama.cpp's
            // C API does not expose template kwargs, so set its default false.
            const std::string thinkingVariable = "enable_thinking";
            const size_t thinkingVariablePosition = effectiveChatTemplate.find(thinkingVariable);
            if (thinkingVariablePosition != std::string::npos) {
                // llama_chat_apply_template() has no kwargs parameter. Force every
                // supported default(true) expression for this template to false.
                size_t defaultPosition = 0;
                while ((defaultPosition = effectiveChatTemplate.find("default(true)", defaultPosition)) != std::string::npos) {
                    effectiveChatTemplate.replace(defaultPosition, 13, "default(false)");
                    defaultPosition += 14;
                }
                lfm3ThinkingDisabled = true;
            }
        }

        const int32_t formattedSize = llama_chat_apply_template(
            effectiveChatTemplate.c_str(), messages, 2, true, nullptr, 0);
        if (formattedSize <= 0) {
            return fail("llama.cpp could not apply the GGUF's embedded chat template.");
        }
        std::vector<char> formattedBuffer(static_cast<size_t>(formattedSize) + 1, '\0');
        const int32_t formattedLength = llama_chat_apply_template(
            effectiveChatTemplate.c_str(), messages, 2, true,
            formattedBuffer.data(), static_cast<int32_t>(formattedBuffer.size()));
        if (formattedLength <= 0 ||
            formattedLength > static_cast<int32_t>(formattedBuffer.size())) {
            return fail("llama.cpp returned an invalid formatted chat prompt.");
        }
        std::string formattedPrompt(
            formattedBuffer.data(), static_cast<size_t>(formattedLength));
        bool lfm3ClosedThinkingPrefix = false;
        if (state->isLfm3) {
            if (formattedPrompt.size() >= 7 &&
                formattedPrompt.compare(formattedPrompt.size() - 7, 7, "<think>") == 0) {
                // Close a template-provided empty thinking prefix immediately.
                formattedPrompt += "</think>\n";
                lfm3ClosedThinkingPrefix = true;
                lfm3ThinkingDisabled = true;
            } else {
                const size_t assistantPrefix = formattedPrompt.rfind("<|im_start|>assistant");
                if (assistantPrefix != std::string::npos &&
                    formattedPrompt.find_first_not_of(" \t\r\n", assistantPrefix + 22) == std::string::npos) {
                    // Explicitly prefill an empty, closed think block. This prevents
                    // LFM3 from opening an unbounded reasoning block as token one.
                    formattedPrompt += "<think>\n</think>\n";
                    lfm3ClosedThinkingPrefix = true;
                    lfm3ThinkingDisabled = true;
                }
            }
        }
        // Any unexpected reasoning emitted despite the template switch is
        // removed before Kotlin receives output.
        progress.publish(std::string("CHAT_FORMAT_APPLIED family=") +
            (effectiveChatTemplate.find("<|im_start|>") != std::string::npos
                ? "ChatML" : "model-native") +
            " qwen3_no_think=" + (state->isQwen3 ? "yes" : "no") +
            " qwen3_template_thinking_disabled=" + (qwen3ThinkingDisabled ? "yes" : "no") +
            " lfm3_thinking_disabled=" + (lfm3ThinkingDisabled ? "yes" : "no") +
            " lfm3_closed_prefix_fallback=" + (lfm3ClosedThinkingPrefix ? "yes" : "no") +
            " lfm3_think_filter=yes");

        progress.publish("TOKENIZING");
        if (formattedPrompt.size() > static_cast<size_t>(INT32_MAX)) return fail("Prompt exceeds tokenizer limits.");
        if (preempted()) return preemptionFailure();
        if (expired()) return fail("Deadline reached before tokenization.", true);
        const int32_t length = static_cast<int32_t>(formattedPrompt.size());
        const int32_t needed = -llama_tokenize(state->vocab, formattedPrompt.c_str(), length, nullptr, 0, true, true);
        if (needed <= 0) return fail("Prompt tokenization returned no tokens.");
        std::vector<llama_token> tokens(static_cast<size_t>(needed));
        const int32_t count = llama_tokenize(state->vocab, formattedPrompt.c_str(), length,
            tokens.data(), needed, true, true);
        if (count <= 0) return fail("Prompt tokenization failed.");
        tokens.resize(static_cast<size_t>(count));
        promptTokenCount = count;
        progress.publish("TOKENIZING nTokens=" + std::to_string(count));
        if (preempted()) return preemptionFailure();
        if (expired()) return fail("Deadline reached during tokenization.", true);

        const uint32_t ctx = llama_n_ctx(state->context);
        const uint32_t batch = llama_n_batch(state->context);
        if (!ctx || !batch) return fail("llama.cpp reported zero context or batch capacity.");
        if (tokens.size() >= ctx) return fail("Prompt exceeds available context capacity.");

        llama_memory_clear(llama_get_memory(state->context), true);
        llama_sampler_reset(state->sampler);
        stage = Stage::PROMPT_DECODE;
        promptStarted = std::chrono::steady_clock::now();
        promptTimerStarted = true;
        state->decodeStartNanos.store(nowNanos(), std::memory_order_relaxed);
        state->decodeStartCpuNanos.store(threadCpuNanos(), std::memory_order_relaxed);
        state->lastProgressPublishNanos.store(
            state->decodeStartNanos.load(std::memory_order_relaxed), std::memory_order_relaxed);
        state->progressSink.store(&progress, std::memory_order_release);
        const int32_t chunkCapacity = static_cast<int32_t>(batch);
        const int32_t chunkCount = (count + chunkCapacity - 1) / chunkCapacity;
        for (int32_t chunkIndex = 0; chunkIndex < chunkCount; ++chunkIndex) {
            if (preempted()) return preemptionFailure();
            if (expired()) return fail("Prompt prefill exceeded the 90-second native deadline.", true);
            const int32_t tokenOffset = chunkIndex * chunkCapacity;
            const int32_t chunkTokens = std::min(chunkCapacity, count - tokenOffset);
            progress.publish(
                "PROMPT_DECODE chunk=" + std::to_string(chunkIndex + 1) +
                "/" + std::to_string(chunkCount) +
                " tokens=" + std::to_string(tokenOffset + chunkTokens) +
                "/" + std::to_string(count)
            );
            // Only the final token of the complete prompt requests logits.
            const bool outputFinalPromptLogits = chunkIndex == chunkCount - 1;
            const int32_t promptStatus = decodeTokenBatch(
                state->context, tokens.data() + tokenOffset, chunkTokens,
                static_cast<llama_pos>(tokenOffset), outputFinalPromptLogits,
                "PROMPT_DECODE"
            );
            if (promptStatus != 0) {
                if (state->abortCallbackFired.load(std::memory_order_relaxed)) progress.publish("ABORT_CALLBACK_FIRED");
                if (preempted()) return preemptionFailure();
                if (expired()) return fail("Prompt decode exceeded the 90-second native deadline.", true);
                return fail(
                    "llama_decode(prompt chunk " + std::to_string(chunkIndex + 1) +
                    "/" + std::to_string(chunkCount) + ") returned status " +
                    std::to_string(promptStatus) + "."
                );
            }
        }

        promptElapsedMs = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - promptStarted).count();
        promptTimerStarted = false;
        const uint32_t remaining = ctx - static_cast<uint32_t>(count);
        constexpr uint32_t MAX_GENERATION_TOKENS = 512;
        constexpr uint32_t MAX_LFM3_GENERATION_TOKENS = 96;
        const uint32_t modelLimit = state->isLfm3
            ? MAX_LFM3_GENERATION_TOKENS
            : MAX_GENERATION_TOKENS;
        const uint32_t requestedLimit = std::min(
            static_cast<uint32_t>(maxTokens), modelLimit);
        const int32_t limit = static_cast<int32_t>(std::min(requestedLimit, remaining));
        progress.publish("GENERATION_BUDGET requested=" + std::to_string(maxTokens) +
            " effective=" + std::to_string(limit) +
            " model_cap=" + std::to_string(modelLimit) + " hard_cap=512");
        if (limit <= 0) return fail("No context capacity remains for generated tokens.");
        std::string output;
        generatedStarted = std::chrono::steady_clock::now();
        generatedTimerStarted = true;
        for (int32_t i = 0; i < limit; ++i) {
            progress.publish("TOKEN_GEN " + std::to_string(i + 1) + "/" + std::to_string(limit));
            if (preempted()) return preemptionFailure();
            if (expired()) return fail("Native generation exceeded the 90-second deadline.", true);
            stage = Stage::SAMPLING;
            progress.publish("SAMPLING");
            const llama_token token = llama_sampler_sample(state->sampler, state->context, -1);
            if (token == LLAMA_TOKEN_NULL) return fail("Sampler returned LLAMA_TOKEN_NULL.");
            const std::string piece = tokenText(state->vocab, token);
            if (llama_vocab_is_eog(state->vocab, token) || piece == "<|im_end|>") {
                generatedElapsedMs = std::chrono::duration_cast<std::chrono::milliseconds>(
                    std::chrono::steady_clock::now() - generatedStarted).count();
                generatedTimerStarted = false;
                stage = Stage::COMPLETE;
                return resultJson(env, true, false, stageName(stage),
                    "End-of-generation token received. | " + timingSummary(), stripThinkingBlocks(output));
            }
            ++generatedTokenCount;
            output += piece;
            if (i + 1 >= limit) break;
            if (preempted()) return preemptionFailure();
            if (expired()) return fail("Native generation exceeded the 90-second deadline.", true);
            stage = Stage::TOKEN_LOOP;
            // Each generated token produces logits for the next sample.
            const int32_t status = decodeTokenBatch(
                state->context, &token, 1,
                static_cast<llama_pos>(count + i), true,
                "TOKEN_LOOP"
            );
            if (status != 0) {
                if (state->abortCallbackFired.load(std::memory_order_relaxed)) progress.publish("ABORT_CALLBACK_FIRED");
                if (preempted()) return preemptionFailure();
                if (expired()) return fail("Token decode exceeded the 90-second native deadline.", true);
                return fail("llama_decode(token) returned status " + std::to_string(status) + ".");
            }
        }
        generatedElapsedMs = std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now() - generatedStarted).count();
        generatedTimerStarted = false;
        stage = Stage::COMPLETE;
        return resultJson(env, true, false, stageName(stage),
            "Generation completed at token limit. | " + timingSummary(), stripThinkingBlocks(output));
    } catch (const std::exception& e) {
        if (preempted()) return preemptionFailure();
        return fail(std::string("Native exception: ") + e.what(), expired());
    } catch (...) {
        if (preempted()) return preemptionFailure();
        return fail("Unknown native generation failure.", expired());
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_socialsim_app_ai_runtime_LlamaCppBridge_nativeRequestPreemption(
    JNIEnv*, jobject, jlong handle) {
    auto state = findModel(handle);
    if (state) {
        state->preemptRequested.store(true, std::memory_order_relaxed);
        LOG_INFO("Requested cooperative preemption for native model handle %lld.",
            static_cast<long long>(handle));
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_socialsim_app_ai_runtime_LlamaCppBridge_nativeClearPreemption(
    JNIEnv*, jobject, jlong handle) {
    auto state = findModel(handle);
    if (state) {
        state->preemptRequested.store(false, std::memory_order_relaxed);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_socialsim_app_ai_runtime_LlamaCppBridge_nativeUnloadModel(
    JNIEnv*, jobject, jlong handle) {
    std::shared_ptr<ModelState> state;
    {
        std::lock_guard<std::mutex> lock(registryMutex);
        auto it = registry.find(handle);
        if (it == registry.end()) return;
        state = it->second;
    }
    {
        std::lock_guard<std::mutex> generationLock(state->generationMutex);
        state->closing.store(true);
        std::lock_guard<std::mutex> registryLock(registryMutex);
        registry.erase(handle);
    }
    // In-flight JNI calls retain shared ownership; destruction happens after they release it.
    LOG_INFO("Model handle %lld unloaded safely.", static_cast<long long>(handle));
}
