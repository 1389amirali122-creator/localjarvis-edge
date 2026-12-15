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

package com.google.ai.edge.gallery.services.asr

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.ai.edge.gallery.data.DataStoreRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.VoskModel

private const val TAG = "AGVoskSttService"
private const val SAMPLE_RATE_HZ = 16000
/** DataStore secret key under which the absolute path of the Persian Vosk model folder is kept. */
const val PREF_VOSK_MODEL_PATH = "localjarvis_vosk_model_path"

/**
 * LocalJarvis: standalone Vosk offline speech recognition service for Persian (fa).
 *
 * This is intentionally a **separate** service from the [AsrService] pipeline that ships with the
 * upstream Edge Gallery. Those engines (System speech, MLKit, MediaPipe) do not include offline
 * Persian, and wiring a fifth engine into the existing exhaustive `when` blocks across
 * [AsrModelRegistry] / [ConfigAudioTabMapper] / [SettingsDialog] would risk breaking the upstream
 * ASR engine picker UI. Instead, LocalJarvis-specific screens call [startRecording] directly,
 * while the upstream pipeline keeps working unchanged.
 *
 * The Persian Vosk acoustic model is loaded from a folder on the user's storage. The folder path
 * is persisted in [DataStoreRepository] (as a secret under [PREF_VOSK_MODEL_PATH]) and can be set
 * from the LocalJarvis settings screen. The model itself is the standard
 * `vosk-model-small-fa-0.4` (or any compatible Persian Vosk model) — see
 * https://alphacephei.com/vosk/models .
 *
 * Threading: [prepare] loads the native model on a background dispatcher and is safe to call from
 * the main thread. [startRecording] opens the microphone, streams 16 kHz 16-bit mono PCM into
 * Vosk, and emits cumulative transcript strings on the calling coroutine's dispatcher.
 *
 * The Vosk JNI native library (`libvosk.so`) is shipped by `com.alphacephei:vosk-android`, which
 * is added as a dependency in `app/build.gradle.kts`.
 */
class VoskSttService
@JvmOverloads
constructor(
  private val context: Context,
  private val dataStoreRepository: DataStoreRepository,
  /**
   * Overridable factory that creates a [VoskModel] from a directory path. Tests inject a fake
   * that returns a mock model so the service can be exercised without the native Vosk build.
   */
  internal var modelFactory: (String) -> VoskModel = { path -> VoskModel(path) },
  private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {

  /** Reactive lifecycle status of this service, mirroring [AsrServiceStatus] semantics. */
  private val _status = MutableStateFlow<AsrServiceStatus>(AsrServiceStatus.Unknown)
  val status: StateFlow<AsrServiceStatus> = _status.asStateFlow()

  private val _amplitude = MutableStateFlow(0f)
  /** Normalized microphone amplitude in `[0f, 1f]` during recording, or `0f` when idle. */
  val currentAmplitude: StateFlow<Float> = _amplitude.asStateFlow()

  @Volatile private var model: VoskModel? = null
  @Volatile private var speechService: SpeechService? = null
  @Volatile private var activeRecorder: AudioRecord? = null

  /**
   * Set by [stopRecording] to tell the recording loop to flush the final result before exiting.
   * When `false` (set by [cancelRecording]), the loop tears down without emitting a final result.
   */
  @Volatile private var isActiveStop: Boolean = false

  /** Persists [path] (or clears it when null/blank) as the active Vosk model directory. */
  fun setModelPath(path: String?) {
    val normalized = path?.trim().orEmpty()
    if (normalized.isBlank()) {
      dataStoreRepository.deleteSecret(PREF_VOSK_MODEL_PATH)
    } else {
      dataStoreRepository.saveSecret(PREF_VOSK_MODEL_PATH, normalized)
    }
  }

  /** Returns the persisted Vosk model directory, or the empty string if none has been set. */
  fun getModelPath(): String = dataStoreRepository.readSecret(PREF_VOSK_MODEL_PATH).orEmpty()

  /**
   * Loads the Vosk model from the directory returned by [getModelPath].
   *
   * @return `null` on success, or an error message describing why the model could not be loaded
   *   (no path set, directory missing, native load failure, ...).
   */
  suspend fun prepare(): String? = withContext(Dispatchers.IO) {
    if (model != null) {
      _status.value = AsrServiceStatus.Ready
      return@withContext null
    }
    val path = getModelPath()
    if (path.isBlank()) {
      _status.value = AsrServiceStatus.NotDownloaded
      return@withContext "Vosk model folder is not set. Open Settings and pick the Persian Vosk model folder."
    }
    val dir = java.io.File(path)
    val looksLikeVoskModel =
      dir.isDirectory &&
        (java.io.File(dir, "am").exists() || java.io.File(dir, "conf").exists() || java.io.File(dir, "ivector").exists())
    if (!looksLikeVoskModel) {
      _status.value = AsrServiceStatus.Unavailable
      return@withContext "Folder '$path' does not look like a Vosk model. Expected an 'am/' or 'conf/' subdirectory."
    }
    _status.value = AsrServiceStatus.Initializing
    try {
      val loaded = modelFactory(path)
      model = loaded
      _status.value = AsrServiceStatus.Ready
      null
    } catch (e: CancellationException) {
      throw e
    } catch (e: Throwable) {
      Log.e(TAG, "Failed to load Vosk model from $path", e)
      _status.value = AsrServiceStatus.Failed
      e.message ?: "Failed to load Vosk model: ${e.javaClass.simpleName}"
    }
  }

  /** Releases the native model and any in-flight [SpeechService]. Safe to call repeatedly. */
  fun release() {
    runCatching { speechService?.stop() }
    runCatching { speechService?.shutdown() }
    speechService = null
    runCatching { activeRecorder?.release() }
    activeRecorder = null
    runCatching { model?.close() }
    model = null
    _status.value = AsrServiceStatus.Unknown
  }

  /**
   * Starts a live microphone recognition session and emits cumulative transcript updates.
   *
   * Each emission is the full recognized text so far (partial during recording, final after Vosk
   * reports the result). The flow completes when recording stops — either by calling
   * [stopRecording] (graceful, flushes the final result) or [cancelRecording] (immediate).
   *
   * @throws AsrServiceError.AudioPermissionDenied when RECORD_AUDIO is not granted.
   * @throws AsrServiceError.ModelNotDownloaded when [prepare] has not succeeded.
   */
  fun startRecording(@Suppress("UNUSED_PARAMETER") options: AsrRecordingOptions = AsrRecordingOptions.DEFAULT): Flow<String> =
    flow {
      val activeModel =
        model ?: throw AsrServiceError.ModelNotDownloaded(
          IllegalStateException("Vosk model not loaded. Call prepare() first.")
        )
      if (!hasRecordPermission()) {
        throw AsrServiceError.AudioPermissionDenied()
      }
      _status.value = AsrServiceStatus.Recognizing
      isActiveStop = false

      val transcriptBuffer = StringBuilder()
      val service = SpeechService(activeModel, SAMPLE_RATE_HZ.toFloat()).also { speechService = it }
      val listener =
        object : RecognitionListener {
          override fun onPartialResult(hypothesis: String?) {
            hypothesis ?: return
            val partial = parsePartial(hypothesis)
            if (partial.isNotEmpty()) {
              // We can't suspend in a callback; pass the partial back via the shared buffer.
              // The recording loop polls this buffer and emits a combined transcript update.
              lastPartialText = partial
            }
          }

          override fun onResult(hypothesis: String?) {
            hypothesis ?: return
            val text = parseFinal(hypothesis)
            if (text.isNotEmpty()) {
              transcriptBuffer.append(text)
              lastFinalText = transcriptBuffer.toString()
            }
          }

          override fun onFinalResult(hypothesis: String?) {
            hypothesis ?: return
            val text = parseFinal(hypothesis)
            if (text.isNotEmpty()) {
              transcriptBuffer.append(text)
              lastFinalText = transcriptBuffer.toString()
            }
          }

          override fun onError(exception: Exception?) {
            Log.e(TAG, "Vosk recognition error", exception)
          }

          override fun onTimeout() {
            Log.d(TAG, "Vosk recognition timed out")
          }
        }
      service.startListening(listener)

      // Pump 16-bit PCM from the microphone into Vosk until cancelled or stopped.
      val bufferSize =
        AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
          )
          .coerceAtLeast(8192)
      val recorder =
        AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize,
          )
          .also { activeRecorder = it }
      if (recorder.state != AudioRecord.STATE_INITIALIZED) {
        recorder.release()
        activeRecorder = null
        service.stop()
        _status.value = AsrServiceStatus.Failed
        throw AsrServiceError.AudioRecordingFailed(IllegalStateException("AudioRecord init failed"))
      }
      recorder.startRecording()
      val chunk = ShortArray(bufferSize)
      var lastEmitted = ""
      try {
        while (coroutineContext.isActive) {
          ensureActive()
          val read = recorder.read(chunk, 0, chunk.size)
          if (read <= 0) break
          updateAmplitude(chunk, read)
          service.acceptWaveForm(chunk, read)

          // Surface any new partial or final text. The callbacks above are invoked on the
          // SpeechService's internal thread, so we only read the latest value here.
          val finalNow = lastFinalText
          val partialNow = lastPartialText
          val combined = if (finalNow.isNotEmpty()) finalNow + partialNow else partialNow
          if (combined.isNotEmpty() && combined != lastEmitted) {
            lastEmitted = combined
            emit(combined)
          }
          if (isActiveStop) break
        }
      } catch (e: CancellationException) {
        if (isActiveStop) {
          service.stop()
        } else {
          service.cancel()
        }
        throw e
      } finally {
        runCatching { recorder.stop() }
        recorder.release()
        activeRecorder = null
        runCatching { service.stop() }
        runCatching { service.shutdown() }
        speechService = null
        _status.value = AsrServiceStatus.Ready
      }
    }

  /** Latest partial transcript pushed by Vosk's `onPartialResult`. Read by the recording loop. */
  @Volatile private var lastPartialText: String = ""
  /** Latest cumulative final transcript pushed by Vosk's `onResult`/`onFinalResult`. */
  @Volatile private var lastFinalText: String = ""

  /** Gracefully stops the active recording session, flushing the final transcript. */
  fun stopRecording() {
    isActiveStop = true
    // Wake the recording loop: a zero-length read returns immediately. The loop then breaks
    // out and calls SpeechService.stop() which flushes the final result via onFinalResult.
    runCatching { speechService?.stop() }
  }

  /** Immediately cancels the active recording session and discards any pending result. */
  fun cancelRecording() {
    isActiveStop = false
    runCatching { speechService?.cancel() }
  }

  private fun hasRecordPermission(): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
      PackageManager.PERMISSION_GRANTED

  private fun updateAmplitude(chunk: ShortArray, n: Int) {
    if (n <= 0) return
    var max = 0
    for (i in 0 until n) {
      val v = kotlin.math.abs(chunk[i].toInt())
      if (v > max) max = v
    }
    _amplitude.value = (max / 32767f).coerceIn(0f, 1f)
  }

  /** Extracts the `"partial"` text from a Vosk partial-result JSON payload. */
  private fun parsePartial(json: String): String =
    runCatching { JSONObject(json).optString("partial", "") }.getOrDefault("")

  /** Extracts the `"text"` field from a Vosk (final) result JSON payload. */
  private fun parseFinal(json: String): String =
    runCatching { JSONObject(json).optString("text", "").trim() }.getOrDefault("")
}

/**
 * Process-wide singleton holder for [VoskSttService]. The service is not registered as a Hilt
 * [AsrService] (see class docs), so callers obtain it via this factory.
 */
object VoskSttServiceHolder {
  @Volatile private var instance: VoskSttService? = null

  fun get(context: Context, dataStoreRepository: DataStoreRepository): VoskSttService {
    instance?.let { return it }
    synchronized(this) {
      instance?.let { return it }
      val created = VoskSttService(context.applicationContext, dataStoreRepository)
      instance = created
      return created
    }
  }
}
