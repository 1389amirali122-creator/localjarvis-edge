/*
 * Copyright 2026 Google LLC
 * Copyright 2026 LocalJarvis contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.ai.edge.gallery.runtime

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.ai.edge.gallery.common.metrics.MetricsTracker
import com.google.ai.edge.gallery.data.ConfigKeys
import com.google.ai.edge.gallery.data.DEFAULT_MAX_OUTPUT_TOKEN
import com.google.ai.edge.gallery.data.DEFAULT_MAX_TOKEN
import com.google.ai.edge.gallery.data.DEFAULT_TEMPERATURE
import com.google.ai.edge.gallery.data.DEFAULT_TOPK
import com.google.ai.edge.gallery.data.DEFAULT_TOPP
import com.google.ai.edge.gallery.data.Model
import com.google.ai.edge.gallery.data.markInitializationFailed
import com.google.ai.edge.gallery.data.markInitializationStarted
import com.google.ai.edge.gallery.data.markInitialized
import com.google.ai.edge.gallery.data.resetInitialization
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ToolProvider
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "AGLlamaCppModelHelper"

/**
 * LocalJarvis: [LlmModelHelper] implementation backed by llama.cpp (GGUF).
 *
 * The upstream Edge Gallery only loads `.litertlm` files via [com.google.ai.edge.gallery.ui.llmchat
 * .LlmChatModelHelper]. This helper is the secondary runtime used for `.gguf` models that the user
 * imports via the Storage Access Framework (see [com.google.ai.edge.gallery.ui.modelmanager
 * .ModelManagerViewModel.importCustomModelFile]).
 *
 * The actual inference is performed by the JNI bridge implemented in
 * `Android/src/app/src/main/cpp/llama_jni.cpp`, which in turn links against the prebuilt
 * `libllama.so` / `libggml.so` shipped under `Android/src/app/src/main/jniLibs/arm64-v8a/`. The
 * JNI bridge is loaded on first use via [ensureNativeLoaded]; if the native library is missing
 * (e.g. the user installed a build that did not vendor the prebuilt `.so` files), every
 * inference call surfaces a clear error message instead of crashing.
 *
 * The helper is intentionally a secondary runtime: when [loadModel] is called for a model whose
 * [Model.backendSpec] is NOT `RuntimeType.LLAMA_CPP`, callers should keep using
 * [com.google.ai.edge.gallery.ui.llmchat.LlmChatModelHelper]. The dispatcher in
 * [com.google.ai.edge.gallery.ui.llmchat.LlmChatSessionViewModel] routes based on
 * `model.backendSpec.runtimeType` and falls back to the LiteRT-LM helper for any unrecognized
 * runtime.
 *
 * The Kotlin surface mirrors [com.google.ai.edge.gallery.ui.llmchat.LlmChatModelHelper] so the
 * chat UI's plumbing (clean-up listeners, inference jobs, etc.) works unchanged.
 */
object LlamaCppModelHelper : LlmModelHelper {

  // Indexed by model name.
  private val cleanUpListeners: MutableMap<String, CleanUpListener> = mutableMapOf()

  @Suppress("GlobalCoroutineDispatchers", "AndroidLintDispatcherUsage")
  internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

  /** Whether the native `liblocaljarvis.so` bridge has been loaded into the process. */
  private val nativeLoaded = AtomicBoolean(false)

  /** Active llama.cpp sessions, indexed by model name. */
  private val sessions: ConcurrentHashMap<String, LlamaCppSession> = ConcurrentHashMap()

  /** In-flight initialization jobs, indexed by model name, so that [cleanUp] can cancel them. */
  private val initJobs: ConcurrentHashMap<String, Job> = ConcurrentHashMap()

  /**
   * Loads `liblocaljarvis.so` (the JNI bridge that depends on `libllama.so` / `libggml.so`) on
   * first use. Returns `true` on success or `false` if the prebuilt libraries were not vendored
   * into the APK (in which case [loadModel] reports a user-actionable error).
   */
  private fun ensureNativeLoaded(): Boolean {
    if (nativeLoaded.get()) return true
    return try {
      System.loadLibrary("localjarvis")
      nativeLoaded.set(true)
      Log.i(TAG, "Loaded liblocaljarvis.so for llama.cpp GGUF inference.")
      true
    } catch (e: UnsatisfiedLinkError) {
      Log.w(
        TAG,
        "liblocaljarvis.so could not be loaded. .gguf models will not run on this build. " +
          "Drop the prebuilt .so files into jniLibs/arm64-v8a/ to enable GGUF support.",
        e,
      )
      false
    } catch (e: Throwable) {
      Log.w(TAG, "Failed to load liblocaljarvis.so", e)
      false
    }
  }

  /** State held for a single loaded .gguf model. */
  private class LlamaCppSession(
    /** The native handle returned by `llama_jni_load`. */
    val handle: Long,
    /** The absolute path of the .gguf file this session was loaded from. */
    val modelPath: String,
    /** Optional [MetricsTracker] for latency / throughput telemetry. */
    val metricsTracker: MetricsTracker? = null,
    /** The system instruction used to seed the active conversation, if any. */
    @Volatile var systemInstructionText: String? = null,
    /** The rolling transcript of the conversation, used to re-feed context on each turn. */
    val chatHistory: StringBuilder = StringBuilder(),
    /** Guard for cancelling an in-flight generation. */
    @Volatile var inferenceJob: Job? = null,
  )

  override fun initialize(
    context: Context,
    model: Model,
    taskId: String,
    supportImage: Boolean,
    supportAudio: Boolean,
    onDone: (String) -> Unit,
    systemInstruction: Contents?,
    tools: List<ToolProvider>,
    enableConversationConstrainedDecoding: Boolean,
    initialMessages: List<Message>,
    coroutineScope: CoroutineScope?,
    enableResponseFormat: Boolean,
  ) {
    val scope = coroutineScope ?: CoroutineScope(ioDispatcher + SupervisorJob())
    initJobs.remove(model.name)?.cancel()
    model.markInitializationStarted()
    val job = scope.launch {
      try {
        val error =
          loadModel(
            context = context,
            model = model,
            taskId = taskId,
            supportImage = supportImage,
            supportAudio = supportAudio,
            onProgress = onDone,
          )
        if (error != null) {
          model.markInitializationFailed()
          onDone(error)
        } else {
          resetConversation(
            model = model,
            supportImage = supportImage,
            supportAudio = supportAudio,
            systemInstruction = systemInstruction,
            tools = tools,
            enableConversationConstrainedDecoding = enableConversationConstrainedDecoding,
            initialMessages = initialMessages,
            enableResponseFormat = enableResponseFormat,
          )
          model.markInitialized()
          onDone("Model loaded.")
        }
      } catch (e: kotlinx.coroutines.CancellationException) {
        Log.i(TAG, "Initialization was cancelled for model '${model.name}'.")
        throw e
      } catch (e: Throwable) {
        Log.e(TAG, "Failed to initialize llama.cpp model '${model.name}'", e)
        model.markInitializationFailed()
        onDone(e.message ?: "Failed to initialize model: ${e.javaClass.simpleName}")
      }
    }
    initJobs[model.name] = job
    job.invokeOnCompletion { initJobs.remove(model.name, job) }
  }

  override suspend fun loadModel(
    context: Context,
    model: Model,
    taskId: String,
    supportImage: Boolean,
    supportAudio: Boolean,
    onProgress: (String) -> Unit,
  ): String? = withContext(ioDispatcher) {
    if (sessions.containsKey(model.name)) {
      Log.d(TAG, "Model '${model.name}' already loaded in LlamaCppModelHelper. Skipping.")
      model.markInitialized()
      return@withContext null
    }
    if (!ensureNativeLoaded()) {
      return@withContext "GGUF runtime is not available in this build. Drop the prebuilt " +
        "libllama.so / libggml.so / liblocaljarvis.so into jniLibs/arm64-v8a/ to enable " +
        ".gguf inference."
    }
    onProgress("Loading ${model.name}…")
    val modelPath = resolveModelPath(context, model)
    if (modelPath == null) {
      return@withContext "Could not find the .gguf file for '${model.name}' on disk. " +
        "Re-import the model from the Model Manager."
    }
    val modelFile = java.io.File(modelPath)
    if (!modelFile.exists()) {
      return@withContext "Model file does not exist at $modelPath. Re-import the model."
    }
    val maxTokens = model.getIntConfigValue(key = ConfigKeys.MAX_TOKENS, defaultValue = DEFAULT_MAX_TOKEN)
    val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
    onProgress("Initializing llama.cpp…")
    val handle =
      try {
        nativeLoad(modelPath, maxTokens, threads)
      } catch (e: Throwable) {
        Log.e(TAG, "llama_jni_load failed for $modelPath", e)
        -1L
      }
    if (handle <= 0L) {
      return@withContext "llama.cpp failed to load $modelPath. The file may be corrupt or " +
        "use an unsupported GGUF version."
    }
    sessions[model.name] = LlamaCppSession(handle = handle, modelPath = modelPath)
    null
  }

  override fun resetConversation(
    model: Model,
    supportImage: Boolean,
    supportAudio: Boolean,
    systemInstruction: Contents?,
    tools: List<ToolProvider>,
    enableConversationConstrainedDecoding: Boolean,
    initialMessages: List<Message>,
    enableResponseFormat: Boolean,
  ) {
    val session = sessions[model.name] ?: return
    session.chatHistory.setLength(0)
    session.systemInstructionText = systemInstruction?.toString()?.takeIf { it.isNotBlank() }
  }

  override fun resetConversationOrThrow(
    model: Model,
    supportImage: Boolean,
    supportAudio: Boolean,
    systemInstruction: Contents?,
    tools: List<ToolProvider>,
    enableConversationConstrainedDecoding: Boolean,
    initialMessages: List<Message>,
    enableResponseFormat: Boolean,
  ) {
    if (!sessions.containsKey(model.name)) {
      throw IllegalStateException("Model '${model.name}' is not loaded.")
    }
    resetConversation(
      model = model,
      supportImage = supportImage,
      supportAudio = supportAudio,
      systemInstruction = systemInstruction,
      tools = tools,
      enableConversationConstrainedDecoding = enableConversationConstrainedDecoding,
      initialMessages = initialMessages,
      enableResponseFormat = enableResponseFormat,
    )
  }

  override fun cleanUp(model: Model, onDone: () -> Unit) {
    initJobs.remove(model.name)?.cancel()
    val session = sessions.remove(model.name)
    if (session != null) {
      // Free on the IO dispatcher so the JNI free never blocks the main thread.
      CoroutineScope(ioDispatcher + SupervisorJob()).launch {
        runCatching { nativeFree(session.handle) }
        cleanUpListeners.remove(model.name)?.invoke()
        model.resetInitialization()
        onDone()
      }
    } else {
      cleanUpListeners.remove(model.name)?.invoke()
      model.resetInitialization()
      onDone()
    }
  }

  override fun runInference(
    model: Model,
    input: String,
    resultListener: ResultListener,
    cleanUpListener: CleanUpListener,
    onError: (message: String) -> Unit,
    images: List<Bitmap>,
    audioClips: List<ByteArray>,
    coroutineScope: CoroutineScope?,
    extraContext: Map<String, String>,
    responseJsonSchema: String?,
  ) {
    val session = sessions[model.name]
    if (session == null) {
      onError("Model '${model.name}' is not loaded. Initialize it first.")
      return
    }
    if (images.isNotEmpty() || audioClips.isNotEmpty()) {
      onError("llama.cpp runtime does not support image or audio input. " +
        "Use a multimodal .litertlm model for vision/audio tasks.")
      return
    }
    cleanUpListeners[model.name] = cleanUpListener
    val scope = coroutineScope ?: CoroutineScope(ioDispatcher + SupervisorJob())
    val maxOutputTokens =
      (extraContext[EXTRA_CONTEXT_MAX_OUTPUT_TOKENS]?.toIntOrNull())
        ?: model.getIntConfigValue(key = ConfigKeys.MAX_OUTPUT_TOKENS, defaultValue = DEFAULT_MAX_OUTPUT_TOKEN)
    val temperature =
      model.getFloatConfigValue(key = ConfigKeys.TEMPERATURE, defaultValue = DEFAULT_TEMPERATURE)
    val topK = model.getIntConfigValue(key = ConfigKeys.TOPK, defaultValue = DEFAULT_TOPK)
    val topP = model.getFloatConfigValue(key = ConfigKeys.TOPP, defaultValue = DEFAULT_TOPP)

    val prompt = buildPrompt(session, input)
    session.chatHistory.append("User: ").append(input).append('\n')

    session.inferenceJob = scope.launch(ioDispatcher) {
      try {
        val partial = StringBuilder()
        val ok =
          nativeGenerate(
            handle = session.handle,
            prompt = prompt,
            maxTokens = maxOutputTokens,
            temperature = temperature,
            topK = topK,
            topP = topP,
            onToken = { token ->
              partial.append(token)
              resultListener(partial.toString(), false, null)
            },
          )
        if (!ok) {
          onError("llama.cpp inference failed. See logcat for details.")
          return@launch
        }
        session.chatHistory.append("Assistant: ").append(partial).append('\n')
        resultListener(partial.toString(), true, null)
      } catch (e: kotlinx.coroutines.CancellationException) {
        resultListener(partialResult = "", done = true, partialThinkingResult = null)
        throw e
      } catch (e: Throwable) {
        Log.e(TAG, "Inference failed for '${model.name}'", e)
        onError(e.message ?: "Inference failed: ${e.javaClass.simpleName}")
      }
    }
  }

  override fun stopResponse(model: Model) {
    sessions[model.name]?.inferenceJob?.cancel()
  }

  /**
   * Returns the absolute path of the .gguf file backing [model]. Imported models live under
   * `<modelsDir>/imports/<fileName>`; the same convention as the LiteRT-LM helper.
   */
  private fun resolveModelPath(context: Context, model: Model): String? {
    val fileName = model.downloadInfo.downloadFileName.ifBlank { model.name }
    if (fileName.isBlank()) return null
    val modelsDir = com.google.ai.edge.gallery.common.getModelStorageDir(context)
    val candidate = java.io.File(java.io.File(modelsDir, "imports"), fileName)
    if (candidate.exists()) return candidate.absolutePath
    // Some users place the model in the models dir root (older layout). Support that too.
    val flat = java.io.File(modelsDir, fileName)
    if (flat.exists()) return flat.absolutePath
    // Finally, accept an absolute path stored verbatim (rare, but handy for power users).
    if (java.io.File(fileName).isAbsolute && java.io.File(fileName).exists()) return fileName
    return null
  }

  /**
   * Builds the full prompt sent to llama.cpp, including the system instruction (if any), the
   * rolling conversation transcript, and the new user turn.
   *
   * Uses a plain `User: / Assistant:` chat template that works acceptably with most open-weight
   * chat-tuned GGUF models when no better chat template is known. Models that ship a custom chat
   * template (e.g. Llama-3, Qwen) can be handled by extending this function to parse the
   * `tokenizer.chat_template` from the GGUF metadata — left as a follow-up.
   */
  private fun buildPrompt(session: LlamaCppSession, userInput: String): String {
    val sb = StringBuilder()
    session.systemInstructionText?.let { sys ->
      if (sys.isNotBlank()) {
        sb.append("System: ").append(sys).append("\n\n")
      }
    }
    if (session.chatHistory.isNotEmpty()) {
      sb.append(session.chatHistory)
    }
    sb.append("User: ").append(userInput).append('\n')
    sb.append("Assistant: ")
    return sb.toString()
  }

  // ----- Native interface (see src/main/cpp/llama_jni.cpp) -----

  /**
   * Loads a .gguf model and returns a positive session handle on success, or `-1L` on failure.
   *
   * @param modelPath Absolute path to the .gguf file on the device filesystem.
   * @param maxTokens Context window size in tokens. Passed as `n_ctx` to llama.cpp.
   * @param threads Number of CPU threads to use for inference.
   */
  private external fun nativeLoad(modelPath: String, maxTokens: Int, threads: Int): Long

  /** Frees a session previously returned by [nativeLoad]. No-op when [handle] is `<= 0`. */
  private external fun nativeFree(handle: Long)

  /**
   * Runs a single inference pass.
   *
   * @param handle Session handle from [nativeLoad].
   * @param prompt Full prompt string (system + history + user turn).
   * @param maxTokens Maximum number of tokens to generate.
   * @param temperature Sampler temperature.
   * @param topK Top-K sampling parameter.
   * @param topP Top-P (nucleus) sampling parameter.
   * @param onToken Callback invoked for each generated token (decoded UTF-8 fragment). The
   *   callback is invoked from the native inference thread; callers must marshal back to the
   *   main thread themselves.
   * @return `true` if generation completed normally, `false` on error.
   */
  private external fun nativeGenerate(
    handle: Long,
    prompt: String,
    maxTokens: Int,
    temperature: Float,
    topK: Int,
    topP: Float,
    onToken: (token: String) -> Unit,
  ): Boolean
}
