package com.google.ai.edge.gallery.runtime

import android.content.Context
import com.google.ai.edge.gallery.data.Model
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Message

/**
 * LlamaCppModelHelper — stub for GGUF support.
 * The actual JNI bridge (llama_jni.cpp) is present but not built
 * because libllama.so is not vendored in the repo.
 * 
 * When .so files are added to jniLibs/, this can be fully implemented.
 * For now, returns an error if a .gguf model is loaded.
 */
object LlamaCppModelHelper : LlmModelHelper {
    
    override fun initialize(
        context: Context,
        model: Model,
        taskId: String,
        supportImage: Boolean,
        supportAudio: Boolean,
        onDone: () -> Unit,
        systemInstruction: String,
        tools: List<com.google.ai.edge.litertlm.ToolProvider>?,
        extraContext: Map<String, String>
    ) {
        // GGUF not available without libllama.so
        onDone()
    }

    override fun runInference(
        prompt: String,
        extraContext: Map<String, String>,
        resultListener: ResultListener,
        cleanUpListener: CleanUpListener,
        images: List<Bitmap>?,
        audio: ByteArray?
    ) {
        resultListener("مدل GGUF در دسترس نیست. لطفاً از فایل .litertlm استفاده کنید.", true, null)
        cleanUpListener()
    }

    override fun reset() {}
    
    override fun cleanUp() {}

    override fun getLlmConversationInstance(): LlmConversationInstance? = null
}
