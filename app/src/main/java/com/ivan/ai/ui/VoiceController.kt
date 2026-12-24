package com.ivan.ai.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.ivan.ai.R
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

enum class VoiceUiState { IDLE, STARTING, LISTENING, STOPPING }

class VoiceController(
    private val context: Context,
    private val onRecognized: (String) -> Unit,
    private val onVoiceStateChanged: (VoiceUiState) -> Unit,
    private val onDiagnosticChanged: (String) -> Unit,
    private val onSpeechStateChanged: (Boolean) -> Unit
) {
    private var textToSpeech: TextToSpeech? = null
    private var speechEnabled = true
    private var ttsReady = false
    @Volatile private var currentPitch = TtsPitch.DEFAULT
    @Volatile private var currentSpeechRate = TtsSpeechRate.DEFAULT
    @Volatile private var selectedVoiceId: String? = null
    @Volatile private var activeUtteranceId: String? = null

    private val handler = Handler(Looper.getMainLooper())
    private val asrExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Ivan-Vosk-ASR").apply { isDaemon = true }
    }

    @Volatile
    private var activeSessionId: Int? = null

    @Volatile
    private var destroyed = false

    @Volatile
    private var modelState = "not-loaded"

    private var watchdog: Runnable? = null
    private var sessionCounter = 0
    private var stopRequestedSessionId: Int? = null
    private var recordAudioGranted = false
    private var currentStage = "idle"
    private var providerDescription =
        "engine=Vosk; mode=offline; language=ru-RU; model=$MODEL_DIRECTORY_NAME; modelState=not-loaded"

    // Session resources are handed to and released through the serialized ASR executor.
    private var speechService: SpeechService? = null
    private var voskRecognizer: Recognizer? = null
    private val recognizedSegments = mutableListOf<String>()

    // Accessed only from asrExecutor.
    private var voskModel: Model? = null

    init {
        textToSpeech = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val languageStatus = textToSpeech?.setLanguage(Locale("ru", "RU"))
                textToSpeech?.setPitch(currentPitch)
                textToSpeech?.setSpeechRate(currentSpeechRate)
                applySelectedRussianVoice()
                ttsReady = languageStatus != TextToSpeech.LANG_MISSING_DATA && languageStatus != TextToSpeech.LANG_NOT_SUPPORTED
                textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String) {
                        if (activeUtteranceId == utteranceId) publishSpeechState(true)
                    }
                    override fun onDone(utteranceId: String) = finishUtterance(utteranceId)
                    override fun onError(utteranceId: String) = finishUtterance(utteranceId)
                    override fun onStop(utteranceId: String, interrupted: Boolean) = finishUtterance(utteranceId)
                })
                if (!ttsReady) showMessage(context.getString(R.string.tts_voice_missing))
            } else {
                ttsReady = false
                showMessage(context.getString(R.string.tts_start_failed))
            }
        }
    }

    fun setPitch(pitch: Float) {
        val safePitch = TtsPitch.normalize(pitch)
        currentPitch = safePitch
        handler.post { textToSpeech?.setPitch(safePitch) }
    }

    fun setSpeechRate(rate: Float) {
        val safeRate = TtsSpeechRate.normalize(rate)
        currentSpeechRate = safeRate
        handler.post { textToSpeech?.setSpeechRate(safeRate) }
    }

    fun setRussianVoice(voiceId: String?) {
        selectedVoiceId = voiceId
        handler.post { applySelectedRussianVoice() }
    }

    fun availableRussianVoices(): List<TtsVoiceOption> {
        val engineVoices = textToSpeech?.voices.orEmpty()
        return TtsVoiceSelection.russianVoices(engineVoices.map {
            TtsVoiceOption(it.name, it.locale.toLanguageTag(), it.name.substringAfterLast("-"))
        })
    }

    private fun applySelectedRussianVoice() {
        val engine = textToSpeech ?: return
        val options = engine.voices.orEmpty().map {
            TtsVoiceOption(it.name, it.locale.toLanguageTag(), it.name)
        }
        val selected = TtsVoiceSelection.resolve(selectedVoiceId, options) ?: return
        val platformVoice = engine.voices?.firstOrNull { it.name == selected.id } ?: return
        runCatching { engine.setVoice(platformVoice) }
            .onFailure { Log.w(TAG, "TTS voice selection failed; system default remains active", it) }
    }

    fun setSpeechEnabled(enabled: Boolean) {
        speechEnabled = enabled
        if (!enabled) stopSpeaking()
    }

    fun speak(text: String) {
        val cleanText = TtsTextSanitizer.clean(text)
        val speechText = TtsPronunciationNormalizer.normalize(originalText = cleanText, protectedSource = text).speech_text
        if (!speechEnabled || !ttsReady || speechText.isBlank()) {
            publishSpeechState(false)
            return
        }
        val utteranceId = "ivan_reply_${System.nanoTime()}"
        activeUtteranceId = utteranceId
        val result = textToSpeech?.speak(speechText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            activeUtteranceId = null
            publishSpeechState(false)
        }
    }

    fun stopSpeaking() {
        activeUtteranceId = null
        textToSpeech?.stop()
        publishSpeechState(false)
    }

    private fun finishUtterance(utteranceId: String) {
        if (activeUtteranceId != utteranceId) return
        activeUtteranceId = null
        publishSpeechState(false)
    }

    private fun publishSpeechState(speaking: Boolean) {
        handler.post { onSpeechStateChanged(speaking) }
    }

    fun toggleListening() {
        try {
            toggleListeningInternal()
        } catch (failure: Throwable) {
            val id = activeSessionId
            Log.e(TAG, "MIC_START_FATAL_GUARD: sessionId=$id; stage=$currentStage; ${failure.javaClass.simpleName}: ${failure.message}", failure)
            if (id != null) runCatching { finishRecognition(id) }
            runCatching { showMessage("Не удалось запустить микрофон. Сеанс остановлен; подробности записаны в журнал.") }
        }
    }

    private fun toggleListeningInternal() {
        if (destroyed) return
        Log.i(TAG, "MIC_TAP: local Vosk toggle; activeSessionId=$activeSessionId")

        val currentId = activeSessionId
        if (currentId != null) {
            if (stopRequestedSessionId != currentId) {
                requestStop(currentId)
            } else {
                Log.w(TAG, "MIC_TAP: cancelling local ASR sessionId=$currentId")
                finishRecognition(currentId)
                showDiagnostic("Локальное распознавание отменено.")
            }
            return
        }

        val id = ++sessionCounter
        activeSessionId = id
        stopRequestedSessionId = null
        recognizedSegments.clear()
        recordAudioGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        providerDescription =
            "engine=Vosk; mode=offline; language=ru-RU; model=$MODEL_DIRECTORY_NAME; " +
                "recordAudioGranted=$recordAudioGranted; modelState=$modelState"
        currentStage = "tap accepted; checking RECORD_AUDIO"
        notifyVoiceStateChanged(VoiceUiState.STARTING)
        Log.i(TAG, diagnostic(id, currentStage))

        if (!recordAudioGranted) {
            val details = diagnostic(id, "permission check failed")
            finishRecognition(id)
            showDiagnostic("Нет разрешения Ivan AI на микрофон. $details")
            return
        }

        currentStage = "loading bundled Russian model and initializing local Vosk"
        publishDiagnostic("Подготовка автономного распознавания речи…")
        scheduleWatchdog(id, MODEL_LOAD_TIMEOUT_MS, "локальная модель не загрузилась")

        asrExecutor.execute {
            var createdRecognizer: Recognizer? = null
            var createdService: SpeechService? = null
            try {
                val loadedModel = voskModel ?: run {
                    modelState = "extracting"
                    val modelDirectory = installModelFromAssets()
                    modelState = "initializing"
                    Model(modelDirectory.absolutePath).also { model ->
                        voskModel = model
                        modelState = "loaded"
                    }.also {
                        Log.i(TAG, "VOSK_MODEL_READY: path=${modelDirectory.absolutePath}")
                    }
                }

                if (destroyed || activeSessionId != id) return@execute

                currentStage = "creating Vosk recognizer at ${SAMPLE_RATE_HZ}Hz"
                val recognizerForSession = Recognizer(loadedModel, SAMPLE_RATE_HZ.toFloat())
                createdRecognizer = recognizerForSession
                currentStage = "creating direct microphone AudioRecord service"
                val serviceForSession = SpeechService(recognizerForSession, SAMPLE_RATE_HZ.toFloat())
                createdService = serviceForSession
                handler.post {
                    if (destroyed || activeSessionId != id) {
                        // The service has not started yet; it is safe to release it here.
                        runCatching { serviceForSession.cancel() }
                        runCatching { serviceForSession.shutdown() }
                        runCatching { recognizerForSession.close() }
                        return@post
                    }

                    voskRecognizer = recognizerForSession
                    speechService = serviceForSession
                    currentStage = "queuing SpeechService startup on serialized ASR worker"
                    Log.i(TAG, "VOSK_AUDIO_START_QUEUED: sessionId=$id; thread=Ivan-Vosk-ASR")

                    // Do not construct/start the microphone capture pipeline from the
                    // overlay's main thread. Some vendor AudioRecord implementations
                    // block or fail during initialization; keep that work off the UI
                    // thread and serialize it with Vosk model/recognizer operations.
                    try {
                        asrExecutor.execute {
                            try {
                                if (destroyed || activeSessionId != id) {
                                    runCatching { serviceForSession.cancel() }
                                    runCatching { serviceForSession.shutdown() }
                                    runCatching { recognizerForSession.close() }
                                    return@execute
                                }
                                currentStage = "starting Vosk SpeechService on ASR worker"
                                Log.i(TAG, "VOSK_AUDIO_START_BEGIN: sessionId=$id; thread=${Thread.currentThread().name}")
                                val started = serviceForSession.startListening(createVoskListener(id))
                                handler.post {
                                    if (!isActive(id)) return@post
                                    if (!started) {
                                        val details = diagnostic(id, "Vosk SpeechService refused to start")
                                        finishRecognition(id)
                                        showDiagnostic("Не удалось запустить локальный захват микрофона. $details")
                                        return@post
                                    }
                                    currentStage = "Vosk SpeechService accepted recording request"
                                    providerDescription =
                                        "engine=Vosk; mode=offline; language=ru-RU; model=$MODEL_DIRECTORY_NAME; " +
                                            "modelState=loaded; sampleRate=${SAMPLE_RATE_HZ}Hz; source=AudioRecord/VOICE_RECOGNITION"
                                    Log.i(TAG, "VOSK_AUDIO_START_ACCEPTED: sessionId=$id")
                                    publishDiagnostic("Локальное распознавание запускается. Говорите после появления статуса прослушивания.")
                                    notifyVoiceStateChanged(VoiceUiState.LISTENING)
                                    scheduleWatchdog(id, SESSION_TIMEOUT_MS, "превышено время одной голосовой сессии")
                                }
                            } catch (failure: Throwable) {
                                Log.e(TAG, "VOSK_AUDIO_START_FAILED: sessionId=$id; thread=${Thread.currentThread().name}", failure)
                                handler.post {
                                    if (isActive(id)) {
                                        val details = diagnostic(id, "Vosk AudioRecord service startup failed", exception = failure)
                                        finishRecognition(id)
                                        showDiagnostic("Не удалось запустить микрофон. $details")
                                    }
                                }
                            }
                        }
                    } catch (failure: Throwable) {
                        Log.e(TAG, "VOSK_AUDIO_START_QUEUE_FAILED: sessionId=$id", failure)
                        val details = diagnostic(id, "could not queue Vosk audio startup", exception = failure)
                        finishRecognition(id)
                        showDiagnostic("Не удалось запустить локальный микрофон. $details")
                    }
                }
            } catch (e: Throwable) {
                Log.e(TAG, "VOSK_INITIALIZATION_FATAL: sessionId=$id; stage=$currentStage", e)
                runCatching { createdService?.cancel() }
                runCatching { createdService?.shutdown() }
                runCatching { createdRecognizer?.close() }
                handler.post {
                    if (activeSessionId == id) {
                        val details = diagnostic(id, "local model/audio initialization failed", exception = e)
                        finishRecognition(id)
                        showDiagnostic("Не удалось подготовить автономный русский STT. Проверьте целостность модели и свободную память. $details")
                    }
                }
            }
        }
    }

    private fun requestStop(id: Int) {
        if (!isActive(id)) return
        stopRequestedSessionId = id
        currentStage = "user requested stop; waiting for local Vosk final result"
        notifyVoiceStateChanged(VoiceUiState.STOPPING)
        publishDiagnostic("Завершаем распознавание и формируем текст…")
        Log.i(TAG, diagnostic(id, currentStage))
        scheduleWatchdog(id, STOP_TIMEOUT_MS, "локальный движок не завершил выдачу текста")

        val service = speechService
        if (service == null) {
            val details = diagnostic(id, "stop requested before microphone service became ready")
            finishRecognition(id)
            showDiagnostic("Подготовка модели ещё не завершена; запись не начиналась. Повторите нажатие через несколько секунд. $details")
            return
        }

        asrExecutor.execute {
            try {
                val stopped = service.stop()
                if (!stopped) {
                    handler.post {
                        if (isActive(id)) {
                            val details = diagnostic(id, "Vosk SpeechService had no active recording thread")
                            finishRecognition(id)
                            showDiagnostic("Локальная запись уже остановлена; текст не получен. $details")
                        }
                    }
                }
            } catch (e: Exception) {
                handler.post {
                    if (isActive(id)) {
                        val details = diagnostic(id, "Vosk stop failed", exception = e)
                        finishRecognition(id)
                        showDiagnostic("Ошибка остановки локального распознавания. $details")
                    }
                }
            }
        }
    }

    private fun createVoskListener(id: Int) = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) {
            if (!isActive(id) || stopRequestedSessionId == id) return
            val partial = parseVoskText(hypothesis, "partial")
            if (partial.isNotBlank()) {
                currentStage = "Vosk partial result received"
                publishDiagnostic("Распознаётся: $partial")
            }
        }

        override fun onResult(hypothesis: String?) {
            if (!isActive(id)) return
            val segment = parseVoskText(hypothesis, "text")
            if (segment.isNotBlank()) {
                recognizedSegments.add(segment)
                currentStage = "Vosk utterance segment accepted"
                Log.i(TAG, "VOSK_SEGMENT_ACCEPTED: sessionId=$id; chars=${segment.length}")
            }
        }

        override fun onFinalResult(hypothesis: String?) {
            if (!isActive(id)) return
            val finalSegment = parseVoskText(hypothesis, "text")
            if (finalSegment.isNotBlank()) recognizedSegments.add(finalSegment)
            val recognizedText = recognizedSegments.joinToString(" ").trim()
            currentStage = "Vosk final result received"
            Log.i(TAG, diagnostic(id, currentStage))
            // The chat model needs substantially more RAM than the microphone capture path.
            // Deliver the recognized text only after the ASR worker has released Vosk's
            // native recognizer and model. finishRecognition completes on the main thread.
            finishRecognition(id, releaseModel = recognizedText.isNotBlank()) {
                if (recognizedText.isNotBlank()) {
                    Log.i(TAG, "VOSK_TEXT_ACCEPTED: sessionId=$id; chars=${recognizedText.length}")
                    // Only explicit Notes commands from the chat service bypass draft insertion.
                    // All other speech and all ASR lifecycle handling remain unchanged.
                    runCatching {
                        val reply = if (context is com.ivan.ai.service.OverlayForegroundService &&
                            com.ivan.ai.plugins.notes.NotesNavigationCommandParser.parse(recognizedText) == null)
                            com.ivan.ai.plugins.notes.NotesChatHandler.handle(context, recognizedText)
                        else null
                        if (reply != null) {
                            Toast.makeText(context, reply, Toast.LENGTH_LONG).show()
                        } else onRecognized(recognizedText)
                    }
                        .onFailure { failure ->
                            Log.e(TAG, "VOSK_RECOGNIZED_CALLBACK_FAILED: sessionId=$id", failure)
                            showDiagnostic("Речь распознана, но не удалось передать текст в чат.")
                        }
                } else {
                    showDiagnostic("Vosk завершил локальную обработку, но речь не распознана. Попробуйте говорить ближе к микрофону.")
                }
            }
        }

        override fun onError(exception: Exception?) {
            if (!isActive(id)) return
            val details = diagnostic(
                id,
                "Vosk local recognition error",
                exception = exception ?: IOException("Unknown Vosk error")
            )
            Log.e(TAG, "VOSK_ERROR: $details")
            finishRecognition(id)
            showDiagnostic("Ошибка локального распознавания или захвата микрофона. $details")
        }

        override fun onTimeout() {
            if (!isActive(id)) return
            val details = diagnostic(id, "Vosk recognition timeout")
            finishRecognition(id)
            showDiagnostic("Истекло время локального распознавания. $details")
        }
    }

    private fun parseVoskText(json: String?, key: String): String {
        if (json.isNullOrBlank()) return ""
        return try {
            JSONObject(json).optString(key, "").trim()
        } catch (e: Exception) {
            Log.w(TAG, "VOSK_JSON_PARSE_FAILED: key=$key; ${e.javaClass.simpleName}: ${e.message}")
            ""
        }
    }

    /**
     * The ZIP is bundled in the APK. It is extracted once to private app storage,
     * so first use and every later recognition work without network access.
     */
    private fun installModelFromAssets(): File {
        val modelDirectory = File(context.filesDir, MODEL_DIRECTORY_NAME)
        val readyMarker = File(modelDirectory, MODEL_READY_MARKER)
        val acousticModel = File(modelDirectory, "am/final.mdl")
        if (readyMarker.isFile && readyMarker.readText() == MODEL_SHA256 && acousticModel.isFile) {
            return modelDirectory
        }

        modelDirectory.deleteRecursively()
        if (!modelDirectory.mkdirs() && !modelDirectory.isDirectory) {
            throw IOException("Cannot create private model directory: ${modelDirectory.absolutePath}")
        }

        val canonicalRoot = modelDirectory.canonicalFile
        context.assets.open(MODEL_ARCHIVE_ASSET).use { asset ->
            ZipInputStream(BufferedInputStream(asset)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val normalizedName = entry.name.replace('\\', '/')
                    val relativeName = normalizedName.removePrefix("$MODEL_DIRECTORY_NAME/")
                    if (relativeName.isNotBlank()) {
                        val output = File(modelDirectory, relativeName)
                        val canonicalOutput = output.canonicalFile
                        if (!canonicalOutput.path.startsWith(canonicalRoot.path + File.separator)) {
                            throw IOException("Unsafe model archive entry: ${entry.name}")
                        }
                        if (entry.isDirectory) {
                            if (!output.mkdirs() && !output.isDirectory) {
                                throw IOException("Cannot create model directory: ${output.absolutePath}")
                            }
                        } else {
                            output.parentFile?.let { parent ->
                                if (!parent.mkdirs() && !parent.isDirectory) {
                                    throw IOException("Cannot create model folder: ${parent.absolutePath}")
                                }
                            }
                            FileOutputStream(output).use { destination -> zip.copyTo(destination) }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }

        if (!acousticModel.isFile) {
            modelDirectory.deleteRecursively()
            throw IOException("Model archive is incomplete: am/final.mdl is missing")
        }
        readyMarker.writeText(MODEL_SHA256)
        Log.i(TAG, "VOSK_MODEL_EXTRACTED: path=${modelDirectory.absolutePath}")
        return modelDirectory
    }

    private fun isActive(id: Int): Boolean = activeSessionId == id

    private fun diagnostic(
        id: Int,
        stage: String,
        exception: Throwable? = null
    ): String {
        val exceptionInfo = exception?.let {
            "; exception=${it.javaClass.simpleName}: ${it.message ?: "no message"}"
        } ?: ""
        return "sessionId=$id; stage=$stage; $providerDescription$exceptionInfo"
    }

    private fun notifyVoiceStateChanged(state: VoiceUiState) {
        try {
            onVoiceStateChanged(state)
        } catch (failure: Throwable) {
            Log.e(TAG, "VOICE_UI_CALLBACK_FAILED: state=$state", failure)
        }
    }

    private fun publishDiagnostic(status: String) {
        try {
            onDiagnosticChanged("$status\n$providerDescription")
        } catch (failure: Throwable) {
            Log.e(TAG, "VOICE_DIAGNOSTIC_CALLBACK_FAILED", failure)
        }
    }

    private fun showDiagnostic(message: String) {
        Log.e(TAG, message)
        publishDiagnostic(message)
        showMessage(message)
    }

    private fun scheduleWatchdog(id: Int, delay: Long, reason: String) {
        if (!isActive(id)) return
        watchdog?.let(handler::removeCallbacks)
        val task = Runnable {
            if (!isActive(id)) return@Runnable
            val details = diagnostic(id, "watchdog timeout: $reason")
            Log.e(TAG, "VOSK_TIMEOUT: $details")
            finishRecognition(id)
            showDiagnostic("Локальный STT остановлен по тайм-ауту. $details")
        }
        watchdog = task
        handler.postDelayed(task, delay)
    }

    /**
     * Invalidates the session first, then releases AudioRecord/Recognizer off the UI thread.
     * Model stays loaded between sessions and is released only when the controller is destroyed.
     */
    private fun finishRecognition(
        expectedId: Int? = activeSessionId,
        releaseModel: Boolean = false,
        afterRelease: (() -> Unit)? = null
    ) {
        if (expectedId != null && activeSessionId != expectedId) return
        watchdog?.let(handler::removeCallbacks)
        watchdog = null
        val completedId = activeSessionId
        activeSessionId = null
        stopRequestedSessionId = null
        currentStage = "idle"
        val service = speechService
        val recognizer = voskRecognizer
        speechService = null
        voskRecognizer = null
        recognizedSegments.clear()

        if (service != null || recognizer != null || releaseModel || afterRelease != null) {
            runCatching {
                asrExecutor.execute {
                    if (service != null) {
                        runCatching { service.cancel() }
                        runCatching { service.shutdown() }
                    }
                    runCatching { recognizer?.close() }
                    if (releaseModel) {
                        runCatching { voskModel?.close() }
                            .onFailure { failure ->
                                Log.w(TAG, "VOSK_MODEL_RELEASE_FAILED: ${failure.javaClass.simpleName}: ${failure.message}")
                            }
                        voskModel = null
                        modelState = "released"
                        providerDescription =
                            "engine=Vosk; mode=offline; language=ru-RU; model=$MODEL_DIRECTORY_NAME; modelState=released"
                        Log.i(TAG, "VOSK_MODEL_RELEASED_AFTER_RECOGNITION")
                    }
                    if (afterRelease != null) {
                        handler.post {
                            runCatching { afterRelease.invoke() }
                                .onFailure { failure ->
                                    Log.e(TAG, "VOSK_AFTER_RELEASE_CALLBACK_FAILED", failure)
                                }
                        }
                    }
                }
            }.onFailure {
                Log.w(TAG, "VOSK_RESOURCE_RELEASE_SKIPPED: ${it.javaClass.simpleName}: ${it.message}")
                if (afterRelease != null) handler.post { runCatching { afterRelease.invoke() } }
            }
        } else {
            if (afterRelease != null) handler.post { runCatching { afterRelease.invoke() } }
        }

        notifyVoiceStateChanged(VoiceUiState.IDLE)
        Log.i(TAG, "VOSK_SESSION_INVALIDATED: completedSessionId=$completedId")
    }

    private fun showMessage(message: String) {
        runCatching { Toast.makeText(context, message, Toast.LENGTH_LONG).show() }
            .onFailure { Log.w(TAG, "VOICE_TOAST_FAILED: ${it.javaClass.simpleName}: ${it.message}") }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        finishRecognition()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        ttsReady = false

        runCatching {
            asrExecutor.execute {
                runCatching { voskModel?.close() }
                voskModel = null
                modelState = "released"
                Log.i(TAG, "VOSK_MODEL_RELEASED")
            }
        }.onFailure {
            Log.w(TAG, "VOSK_MODEL_RELEASE_SKIPPED: ${it.javaClass.simpleName}: ${it.message}")
        }
        asrExecutor.shutdown()
    }

    private companion object {
        const val TAG = "IvanAI.STT.Vosk"
        const val MODEL_DIRECTORY_NAME = "vosk-model-small-ru-0.22"
        const val MODEL_ARCHIVE_ASSET = "vosk-model-small-ru-0.22.zip"
        const val MODEL_READY_MARKER = ".ivan-model-ready"
        const val MODEL_SHA256 = "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4"
        const val SAMPLE_RATE_HZ = 16_000
        const val MODEL_LOAD_TIMEOUT_MS = 120_000L
        const val SESSION_TIMEOUT_MS = 180_000L
        const val STOP_TIMEOUT_MS = 15_000L
    }
}
