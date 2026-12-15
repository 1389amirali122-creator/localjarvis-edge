// llama_jni.cpp — JNI bridge between Kotlin and llama.cpp (b3600 API)
// Fixed: better error logging, file existence check, graceful memory handling
#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <memory>
#include <mutex>
#include <algorithm>
#include <cmath>
#include <random>
#include <sys/stat.h>

extern "C" {
#include "llama.h"
}

#define TAG "LocalJarvisJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

namespace {
    struct LlamaContext {
        llama_model* model = nullptr;
        llama_context* ctx = nullptr;
        std::vector<llama_token> last_tokens;
        bool initialized = false;
        std::string last_error;
    };

    std::mutex g_mutex;
    std::unique_ptr<LlamaContext> g_active;
    std::mt19937 g_rng{std::random_device{}()};
    static bool g_backend_init = false;
}

static bool fileExists(const char* path) {
    struct stat st;
    return stat(path, &st) == 0 && S_ISREG(st.st_mode);
}

static long fileSize(const char* path) {
    struct stat st;
    if (stat(path, &st) == 0) return (long)st.st_size;
    return -1;
}

static void softmax_with_temp(llama_token_data_array* candidates, float temp) {
    if (candidates->size == 0) return;
    float max_logit = -INFINITY;
    for (size_t i = 0; i < candidates->size; i++) {
        if (candidates->data[i].logit > max_logit)
            max_logit = candidates->data[i].logit;
    }
    float sum = 0.0f;
    for (size_t i = 0; i < candidates->size; i++) {
        float v = expf((candidates->data[i].logit - max_logit) / std::max(temp, 0.01f));
        candidates->data[i].p = v;
        sum += v;
    }
    if (sum > 0) {
        for (size_t i = 0; i < candidates->size; i++) candidates->data[i].p /= sum;
    }
}

static llama_token sample_token(llama_token_data_array* candidates) {
    std::sort(candidates->data, candidates->data + candidates->size,
        [](const llama_token_data& a, const llama_token_data& b) {
            return a.p > b.p;
        });
    float r = std::uniform_real_distribution<float>(0.0f, 1.0f)(g_rng);
    float cum = 0.0f;
    for (size_t i = 0; i < candidates->size; i++) {
        cum += candidates->data[i].p;
        if (r <= cum) return candidates->data[i].id;
    }
    return candidates->data[0].id;
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_localjarvis_native_LlamaEngine_nativeInit(
    JNIEnv* env, jobject, jstring jmodelPath,
    jint nCtx, jint nThreads, jint nGpuLayers) {

    std::lock_guard<std::mutex> lock(g_mutex);

    if (g_active && g_active->initialized) {
        llama_free(g_active->ctx);
        llama_free_model(g_active->model);
        g_active->initialized = false;
    }
    if (!g_active) g_active = std::make_unique<LlamaContext>();

    const char* modelPath = env->GetStringUTFChars(jmodelPath, nullptr);
    LOGI("=== Loading model: %s ===", modelPath);

    // Check file exists
    if (!fileExists(modelPath)) {
        LOGE("ERROR: File does not exist: %s", modelPath);
        g_active->last_error = "File does not exist";
        env->ReleaseStringUTFChars(jmodelPath, modelPath);
        return JNI_FALSE;
    }

    long fsize = fileSize(modelPath);
    LOGI("File size: %ld bytes (%.1f MB)", fsize, fsize / 1048576.0);

    if (fsize < 1024) {
        LOGE("ERROR: File too small (%ld bytes), not a valid GGUF", fsize);
        g_active->last_error = "File too small — not a valid GGUF";
        env->ReleaseStringUTFChars(jmodelPath, modelPath);
        return JNI_FALSE;
    }

    // Check GGUF magic (0x46554747 = "GGUF")
    FILE* f = fopen(modelPath, "rb");
    if (f) {
        unsigned int magic = 0;
        fread(&magic, 4, 1, f);
        fclose(f);
        LOGI("GGUF magic: 0x%08X (expected 0x46554747)", magic);
        if (magic != 0x46554747) {
            LOGE("ERROR: Not a GGUF file (magic=0x%08X)", magic);
            g_active->last_error = "Not a GGUF file — wrong magic number";
            env->ReleaseStringUTFChars(jmodelPath, modelPath);
            return JNI_FALSE;
        }
    }

    // Initialize backend once
    if (!g_backend_init) {
        llama_backend_init();
        g_backend_init = true;
        LOGI("llama_backend_init() done");
    }

    // Load model with conservative params
    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = nGpuLayers;
    LOGI("Loading model with llama_load_model_from_file()...");

    g_active->model = llama_load_model_from_file(modelPath, mparams);
    env->ReleaseStringUTFChars(jmodelPath, modelPath);

    if (!g_active->model) {
        LOGE("ERROR: llama_load_model_from_file() returned NULL");
        LOGE("Possible causes: insufficient RAM, corrupted file, unsupported architecture");
        g_active->last_error = "llama.cpp failed to load — check RAM (need ~2x file size) and model format";
        return JNI_FALSE;
    }
    LOGI("Model loaded. vocab=%d, embd=%d",
         llama_n_vocab(g_active->model), llama_n_embd(g_active->model));

    // Create context — start with smaller ctx if requested is too large
    int actual_ctx = nCtx;
    if (actual_ctx > 4096) actual_ctx = 4096;
    LOGI("Creating context n_ctx=%d, n_threads=%d", actual_ctx, nThreads);

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = actual_ctx;
    cparams.n_threads = nThreads;
    cparams.n_threads_batch = nThreads;
    cparams.embeddings = false;

    g_active->ctx = llama_new_context_with_model(g_active->model, cparams);
    if (!g_active->ctx) {
        LOGE("ERROR: llama_new_context_with_model() returned NULL");
        LOGE("Trying with smaller context (512)...");
        cparams.n_ctx = 512;
        g_active->ctx = llama_new_context_with_model(g_active->model, cparams);
        if (!g_active->ctx) {
            LOGE("ERROR: Still failed with ctx=512");
            llama_free_model(g_active->model);
            g_active->model = nullptr;
            g_active->last_error = "Failed to create inference context — try reducing context size";
            return JNI_FALSE;
        }
        LOGI("Context created with fallback ctx=512");
    }

    g_active->last_tokens.clear();
    g_active->last_tokens.push_back(llama_token_bos(g_active->model));

    g_active->initialized = true;
    g_active->last_error.clear();
    LOGI("=== Model loaded successfully ===");
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_localjarvis_native_LlamaEngine_isLoaded(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_active && g_active->initialized ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_localjarvis_native_LlamaEngine_nativeGenerate(
    JNIEnv* env, jobject, jstring jprompt,
    jint maxTokens, jfloat temperature, jfloat topP, jint topK,
    jfloat repeatPenalty) {

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_active || !g_active->initialized) {
        return env->NewStringUTF("[ERROR: Model not loaded]");
    }

    const char* promptChars = env->GetStringUTFChars(jprompt, nullptr);
    std::string prompt(promptChars);
    env->ReleaseStringUTFChars(jprompt, promptChars);

    const bool add_bos = g_active->last_tokens.size() <= 1;
    std::vector<llama_token> prompt_tokens;
    prompt_tokens.resize(prompt.size() + 1);
    int n = llama_tokenize(g_active->model, prompt.c_str(), prompt.size(),
                           prompt_tokens.data(), prompt_tokens.size(),
                           add_bos, false);
    if (n < 0) {
        prompt_tokens.resize(-n);
        n = llama_tokenize(g_active->model, prompt.c_str(), prompt.size(),
                           prompt_tokens.data(), prompt_tokens.size(),
                           add_bos, false);
    }
    prompt_tokens.resize(n);
    LOGI("Prompt: %d tokens", n);

    const int n_batch = 32;
    int64_t n_past = g_active->last_tokens.size() - 1;
    for (size_t i = 0; i < prompt_tokens.size(); ) {
        int n_take = std::min<int>(n_batch, prompt_tokens.size() - i);
        llama_batch batch = llama_batch_get_one(&prompt_tokens[i], n_take, n_past, 0);
        if (llama_decode(g_active->ctx, batch) != 0) {
            LOGE("Decode failed at prompt batch %zu", i);
            // Try to continue — partial context is OK
            break;
        }
        n_past += n_take;
        i += n_take;
    }
    for (auto t : prompt_tokens) g_active->last_tokens.push_back(t);

    llama_token last_token = prompt_tokens.empty() ?
        llama_token_bos(g_active->model) : prompt_tokens.back();

    std::string output;
    output.reserve(512);
    const int n_vocab = llama_n_vocab(g_active->model);
    std::vector<llama_token_data> cand_vec(n_vocab);

    for (int i = 0; i < maxTokens; i++) {
        if (llama_token_is_eog(g_active->model, last_token)) break;

        llama_batch batch = llama_batch_get_one(&last_token, 1, n_past + i, 0);
        if (llama_decode(g_active->ctx, batch) != 0) {
            LOGE("Decode failed at gen step %d", i);
            break;
        }

        float* logits = llama_get_logits_ith(g_active->ctx, batch.n_tokens - 1);
        if (!logits) continue;

        for (int v = 0; v < n_vocab; v++) {
            cand_vec[v].id = v;
            cand_vec[v].logit = logits[v];
            cand_vec[v].p = 0.0f;
        }
        llama_token_data_array candidates;
        candidates.data = cand_vec.data();
        candidates.size = cand_vec.size();
        candidates.sorted = false;

        if (repeatPenalty != 1.0f && g_active->last_tokens.size() > 1) {
            int last_n = std::min<int>(64, (int)g_active->last_tokens.size() - 1);
            llama_sample_repetition_penalties(g_active->ctx, &candidates,
                g_active->last_tokens.data() + g_active->last_tokens.size() - last_n,
                last_n, repeatPenalty, 0.0f, 0.0f);
        }
        if (topK > 0 && topK < (int)candidates.size) {
            llama_sample_top_k(g_active->ctx, &candidates, topK, 1);
        }
        if (topP < 1.0f) {
            llama_sample_top_p(g_active->ctx, &candidates, topP, 1);
        }
        if (temperature <= 0.0f) {
            llama_sample_softmax(g_active->ctx, &candidates);
            last_token = candidates.data[0].id;
        } else {
            softmax_with_temp(&candidates, temperature);
            last_token = sample_token(&candidates);
        }

        g_active->last_tokens.push_back(last_token);
        char buf[64];
        int len = llama_token_to_piece(g_active->model, last_token, buf, sizeof(buf), 0, false);
        if (len > 0) output.append(buf, len);
    }

    LOGI("Generated %zu chars", output.size());
    return env->NewStringUTF(output.c_str());
}

JNIEXPORT void JNICALL
Java_com_localjarvis_native_LlamaEngine_nativeReset(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_active && g_active->initialized) {
        g_active->last_tokens.clear();
        g_active->last_tokens.push_back(llama_token_bos(g_active->model));
        llama_kv_cache_clear(g_active->ctx);
        LOGI("Context reset");
    }
}

JNIEXPORT void JNICALL
Java_com_localjarvis_native_LlamaEngine_nativeClose(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_active) {
        if (g_active->ctx) { llama_free(g_active->ctx); g_active->ctx = nullptr; }
        if (g_active->model) { llama_free_model(g_active->model); g_active->model = nullptr; }
        g_active->initialized = false;
        g_active->last_tokens.clear();
        LOGI("Closed");
    }
}

JNIEXPORT jstring JNICALL
Java_com_localjarvis_native_LlamaEngine_nativeModelInfo(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_active || !g_active->model) {
        return env->NewStringUTF("");
    }
    char buf[512];
    snprintf(buf, sizeof(buf),
        "n_ctx=%d, n_vocab=%d, n_embd=%d",
        llama_n_ctx(g_active->ctx),
        llama_n_vocab(g_active->model),
        llama_n_embd(g_active->model));
    return env->NewStringUTF(buf);
}

JNIEXPORT jstring JNICALL
Java_com_localjarvis_native_LlamaEngine_nativeLastError(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_active && !g_active->last_error.empty()) {
        return env->NewStringUTF(g_active->last_error.c_str());
    }
    return env->NewStringUTF("");
}

}  // extern "C"
