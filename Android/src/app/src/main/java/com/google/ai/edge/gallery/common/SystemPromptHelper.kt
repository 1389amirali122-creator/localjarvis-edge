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

package com.google.ai.edge.gallery.common

import com.google.ai.edge.gallery.data.SystemPromptRepository
import com.google.ai.edge.gallery.data.Task
import kotlinx.coroutines.flow.firstOrNull

/** Helper object for system prompt retrieval and compilation. */
object SystemPromptHelper {

  /**
   * Default Persian system prompt for LocalJarvis.
   *
   * Used as a prefix for the effective system prompt of LLM-chat-style tasks when no
   * user-defined custom prompt overrides the task. It instructs the model to always respond in
   * Persian, to keep responses short and helpful, and to identify itself as LocalJarvis.
   *
   * The prompt is written in Persian so the model treats it as natural language instructions
   * (Persian multilingual LLMs such as Qwen / Aya / Llama-3 fine-tunes follow it well). The
   * English paraphrase in the comment is for maintainers only.
   *
   * English paraphrase:
   * "You are LocalJarvis, a Persian-speaking offline AI assistant. Always respond in Persian
   * unless the user explicitly asks for another language. Keep your answers short, clear, and
   * helpful. You run fully offline on the user's device, so never claim to browse the web or
   * fetch live data. If you do not know the answer, say so honestly in Persian."
   */
  const val JARVIS_PERSIAN_SYSTEM_PROMPT: String =
    "تو «LocalJarvis» هستی، یک دستیار هوش مصنوعی فارسی‌زبان که کاملاً آفلاین روی دستگاه کاربر " +
      "اجرا می‌شود. همیشه به فارسی پاسخ بده، مگر اینکه کاربر صراحتاً زبان دیگری درخواست کند. " +
      "پاسخ‌هایت را کوتاه، واضح و مفید نگه دار. از آنجا که آفلاین هستی، هرگز ادعا نکن که " +
      "به اینترنت متصل هستی یا می‌توانی اطلاعات زنده وب را بازیابی کنی. اگر پاسخ را " +
      "نمی‌دانی، صادقانه به فارسی بگو که نمی‌دانی. در پاسخ‌های خود از نیم‌فاصله و علائم " +
      "نگارشی فارسی استفاده کن."

  /** English fallback prompt, kept for tasks that explicitly request English. */
  const val JARVIS_ENGLISH_SYSTEM_PROMPT: String =
    "You are LocalJarvis, a Persian-speaking offline AI assistant. Always respond in Persian " +
      "unless the user explicitly asks for another language. Keep your answers short, clear, " +
      "and helpful. You run fully offline on the user's device, so never claim to browse the " +
      "web or fetch live data. If you do not know the answer, say so honestly in Persian."

  /**
   * Returns the LocalJarvis Persian system prompt, optionally prepended to [extra].
   *
   * This is a building block for callers that compose their own system prompt and want to keep
   * the Persian personality/behavior instructions consistent.
   */
  fun jarvisPersianSystemPrompt(extra: String? = null): String {
    return if (extra.isNullOrBlank()) {
      JARVIS_PERSIAN_SYSTEM_PROMPT
    } else {
      "$JARVIS_PERSIAN_SYSTEM_PROMPT\n\n$extra"
    }
  }

  /**
   * Retrieves the effective system prompt for the given [Task].
   *
   * Returns the user-defined custom prompt from the [SystemPromptRepository] if available;
   * otherwise, falls back to the task's default system prompt.
   *
   * For the built-in LLM chat task (and the other LLM-driven tasks: Prompt Lab, Agent Skills,
   * Ask Image, Audio Scribe), the LocalJarvis Persian system prompt is prepended to the
   * effective prompt so the assistant stays Persian-speaking by default. The Persian preamble
   * instructs the model to reply in Persian, to keep answers short, and to identify itself as
   * LocalJarvis; it is added whether the rest of the prompt comes from the user's custom
   * override or from the task's built-in default. If the user's custom prompt already starts
   * with the Persian preamble (e.g. saved from a previous session), it is not added twice.
   *
   * @param repo The optional [SystemPromptRepository] for custom overrides. If null, returns the
   *   default.
   * @param task The target [Task] containing the identifier and the default fallback system prompt.
   * @return A [String] representing the effective system prompt instructions.
   */
  suspend fun getEffectiveSystemPrompt(repo: SystemPromptRepository?, task: Task): String {
    val basePrompt =
      if (repo == null) {
        task.defaultSystemPrompt
      } else {
        val customPrompt = repo.getCustomSystemPrompt(task.id).firstOrNull()
        customPrompt ?: task.defaultSystemPrompt
      }
    return prependPersianPreambleIfNeeded(task = task, basePrompt = basePrompt)
  }

  /**
   * Prepends [JARVIS_PERSIAN_SYSTEM_PROMPT] to [basePrompt] when [task] is an LLM-driven task
   * (chat, prompt lab, agent skills, ask image, audio scribe) and [basePrompt] does not already
   * start with the preamble.
   */
  private fun prependPersianPreambleIfNeeded(task: Task, basePrompt: String): String {
    val isLlmTask =
      task.id == com.google.ai.edge.gallery.data.BuiltInTaskId.LLM_CHAT ||
        task.id == com.google.ai.edge.gallery.data.BuiltInTaskId.LLM_PROMPT_LAB ||
        task.id == com.google.ai.edge.gallery.data.BuiltInTaskId.LLM_AGENT_CHAT ||
        task.id == com.google.ai.edge.gallery.data.BuiltInTaskId.LLM_ASK_IMAGE ||
        task.id == com.google.ai.edge.gallery.data.BuiltInTaskId.LLM_ASK_AUDIO ||
        task.id == com.google.ai.edge.gallery.data.BuiltInTaskId.LLM_TEST
    if (!isLlmTask) return basePrompt
    if (basePrompt.startsWith(JARVIS_PERSIAN_SYSTEM_PROMPT)) return basePrompt
    return "$JARVIS_PERSIAN_SYSTEM_PROMPT\n\n$basePrompt"
  }
}
