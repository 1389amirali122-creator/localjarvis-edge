package com.google.ai.edge.gallery.services.asr

import android.content.Context

/**
 * VoskSttService — stub.
 * Vosk dependency is added in build.gradle.kts but the service
 * needs proper integration with Edge Gallery's ASR pipeline.
 * For now, the built-in Audio Scribe is used instead.
 */
class VoskSttService(private val context: Context) {
    fun isAvailable(): Boolean = false
    fun startRecording() {}
    fun stopRecording() {}
    fun cancelRecording() {}
    fun setModelPath(path: String) {}
    fun getModelPath(): String = ""
    fun release() {}
}
