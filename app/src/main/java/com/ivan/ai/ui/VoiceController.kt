package com.ivan.ai.ui
import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.util.Locale

enum class VoiceUiState { IDLE, STARTING, LISTENING, STOPPING }

class VoiceController(
    private val context: Context,
    private val onRecognized: (String) -> Unit,
    private val onVoiceStateChanged: (VoiceUiState) -> Unit,
    private val onDiagnosticChanged: (String) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var speechEnabled = true
    private var ttsReady = false
    private val handler = Handler(Looper.getMainLooper())
    private var watchdog: Runnable? = null
    private var sessionCounter = 0
    private var activeSessionId: Int? = null
    private var stopRequestedSessionId: Int? = null
    // Controlled Huawei diagnostic: allow either online or offline recognition.
    private val preferOfflineRecognition = false
    private var recordAudioGranted = false
    private var providerDescription = "mode=not selected; recordAudioGranted=false; EXTRA_PREFER_OFFLINE=$preferOfflineRecognition"
    private var currentStage = "idle"
    private var usingExplicitProvider = false
    private var fallbackAttempted = false
    private var selectedProviderLabel = "not selected"

    init {
        textToSpeech = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val languageStatus = textToSpeech?.setLanguage(Locale("ru", "RU"))
                ttsReady = languageStatus != TextToSpeech.LANG_MISSING_DATA && languageStatus != TextToSpeech.LANG_NOT_SUPPORTED
                if (!ttsReady) showMessage("Русский голос TTS не найден. Проверьте движок озвучивания.")
            } else {
                ttsReady = false
                showMessage("Не удалось запустить синтез речи.")
            }
        }
    }

    fun setSpeechEnabled(enabled: Boolean) { speechEnabled = enabled; if (!enabled) textToSpeech?.stop() }
    fun speak(text: String) { if (speechEnabled && ttsReady && text.isNotBlank()) textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ivan_reply") }

    fun toggleListening() {
        Log.i(TAG, "MIC_TAP: toggleListening() entered; activeSessionId=$activeSessionId")

        if (recognizer != null) {
            val currentId = activeSessionId
            if (currentId != null && stopRequestedSessionId != currentId) {
                currentStage = "stopListening requested"
                stopRequestedSessionId = currentId
                onVoiceStateChanged(VoiceUiState.STOPPING)
                Log.i(TAG, diagnostic(currentId, currentStage))
                try {
                    recognizer?.stopListening()
                    if (isActive(currentId)) {
                        scheduleWatchdog(currentId, STOP_TIMEOUT_MS, "ожидание результата после остановки")
                    }
                } catch (e: Exception) {
                    val details = diagnostic(currentId, currentStage, exception = e)
                    finishRecognition(currentId)
                    showDiagnostic("Не удалось остановить STT. $details")
                }
                return
            }
            Log.w(TAG, "MIC_TAP: second tap resets previous sessionId=$currentId")
            finishRecognition(currentId)
        }

        val id = ++sessionCounter
        activeSessionId = id
        currentStage = "tap accepted; checking RECORD_AUDIO permission"
        recordAudioGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        providerDescription = "mode=not selected; recordAudioGranted=$recordAudioGranted; EXTRA_PREFER_OFFLINE=$preferOfflineRecognition"
        usingExplicitProvider = false
        fallbackAttempted = false
        selectedProviderLabel = "not selected"
        onVoiceStateChanged(VoiceUiState.STARTING)
        Log.i(TAG, diagnostic(id, currentStage))

        if (!recordAudioGranted) {
            val details = diagnostic(id, "permission check failed")
            finishRecognition(id)
            showDiagnostic("Нет разрешения на микрофон. Откройте Иван AI и разрешите доступ. $details")
            return
        }

        val recognitionAvailable = try {
            SpeechRecognizer.isRecognitionAvailable(context)
        } catch (e: Exception) {
            val details = diagnostic(id, "isRecognitionAvailable() threw", exception = e)
            finishRecognition(id)
            showDiagnostic("Не удалось проверить службу распознавания. $details")
            return
        }
        if (!recognitionAvailable) {
            val details = diagnostic(id, "isRecognitionAvailable() returned false")
            finishRecognition(id)
            showDiagnostic("STT недоступен: Android не нашёл службу распознавания. $details")
            return
        }

        val onDevice = try {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        } catch (e: Exception) {
            Log.w(TAG, diagnostic(id, "isOnDeviceRecognitionAvailable() failed", exception = e))
            false
        }
        providerDescription = describeProvider(onDevice)
        if (!onDevice && electroscopeRejectedForProcess) {
            providerDescription += "; electroscopeBlocked=true; blockReason=previous ERROR_INSUFFICIENT_PERMISSIONS(9); localAsrEngine=not-bundled; directAudioCapture=not-connected-to-asr"
            currentStage = "local fallback unavailable: no bundled ASR engine"
            val details = diagnostic(id, currentStage)
            Log.e(TAG, "STT_LOCAL_ENGINE_UNAVAILABLE: $details")
            finishRecognition(id)
            showDiagnostic("STT остановлен: Electroscope ранее вернул errorCode=9. Повторный вызов службы заблокирован. В приложении пока нет встроенного локального движка распознавания речи; прямой захват аудио без ASR не может преобразовать речь в текст. $details")
            return
        }
        val electroscope = if (onDevice) null else findElectroscopeService()
        usingExplicitProvider = electroscope != null
        fallbackAttempted = electroscope == null
        selectedProviderLabel = electroscope?.flattenToShortString() ?: if (onDevice) "on-device" else "system-default"
        providerDescription += "; requestedService=$ELECTROSCOPE_PACKAGE/$ELECTROSCOPE_CLASS; selectedService=$selectedProviderLabel"
        if (electroscope == null && !onDevice) {
            providerDescription += "; providerFallback=system-default; fallbackReason=Electroscope service missing, disabled, or not exported"
        }
        publishDiagnostic("Службы распознавания обнаружены")
        currentStage = when {
            onDevice -> "creating on-device recognizer"
            electroscope != null -> "creating explicit Electroscope recognizer"
            else -> "creating system-default recognizer"
        }
        Log.i(TAG, diagnostic(id, currentStage))

        try {
            recognizer = when {
                onDevice -> SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                electroscope != null -> SpeechRecognizer.createSpeechRecognizer(context, electroscope)
                else -> SpeechRecognizer.createSpeechRecognizer(context)
            }
            currentStage = "setting RecognitionListener"
            recognizer?.setRecognitionListener(createListener(id))
            currentStage = "startListening() called; waiting for onReadyForSpeech()"
            Log.i(TAG, diagnostic(id, currentStage))
            scheduleWatchdog(id, START_TIMEOUT_MS, "служба не подтвердила запуск")
            recognizer?.startListening(createRecognitionIntent())
        } catch (e: SecurityException) {
            if (usingExplicitProvider && !fallbackAttempted) {
                startDefaultFallback(id, "Electroscope factory/start SecurityException: " + e.message)
            } else {
                val details = diagnostic(id, currentStage, exception = e)
                finishRecognition(id)
                showDiagnostic("Android запретил запуск STT. $details")
            }
        } catch (e: Exception) {
            if (usingExplicitProvider && !fallbackAttempted) {
                startDefaultFallback(id, "Electroscope factory/start exception: " + e.javaClass.simpleName + ": " + e.message)
            } else {
                val details = diagnostic(id, currentStage, exception = e)
                finishRecognition(id)
                showDiagnostic("Сбой запуска STT. $details")
            }
        }
    }

    private fun createListener(id: Int) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!isActive(id) || stopRequestedSessionId == id) return
            currentStage = "onReadyForSpeech: recognizer ready"
            Log.i(TAG, diagnostic(id, currentStage))
            onVoiceStateChanged(VoiceUiState.LISTENING)
            scheduleWatchdog(id, SESSION_TIMEOUT_MS, "нет завершающего ответа службы")
        }
        override fun onBeginningOfSpeech() {
            if (isActive(id) && stopRequestedSessionId != id) {
                currentStage = "onBeginningOfSpeech: user speech detected"
                Log.i(TAG, diagnostic(id, currentStage))
                scheduleWatchdog(id, SESSION_TIMEOUT_MS, "превышено максимальное время распознавания")
            }
        }
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() {
            if (isActive(id)) {
                currentStage = "onEndOfSpeech: waiting for recognition result"
                Log.i(TAG, diagnostic(id, currentStage))
                scheduleWatchdog(id, STOP_TIMEOUT_MS, "служба не вернула результат после окончания речи")
            }
        }
        override fun onError(error: Int) {
            if (!isActive(id)) {
                Log.w(TAG, "STALE_CALLBACK_IGNORED: callback=onError; callbackSessionId=$id; activeSessionId=$activeSessionId")
                return
            }
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                currentStage = "RecognitionListener.onError"
                val reason = if (!recordAudioGranted) {
                    providerDescription += "; appPermissionDenied=true; serviceError=$error"
                    "У Ivan AI отсутствует системное разрешение RECORD_AUDIO."
                } else if (usingExplicitProvider) {
                    electroscopeRejectedForProcess = true
                    providerDescription += "; providerPermissionDenied=true; serviceError=$error; electroscopeBlocked=true; blockReason=ERROR_INSUFFICIENT_PERMISSIONS(9); localAsrEngine=not-bundled"
                    "Electroscope вернул ERROR_INSUFFICIENT_PERMISSIONS при выданном приложению RECORD_AUDIO. Повторный вызов Electroscope заблокирован до перезапуска процесса."
                } else {
                    providerDescription += "; serviceError=$error"
                    "Служба распознавания вернула ERROR_INSUFFICIENT_PERMISSIONS при выданном приложению RECORD_AUDIO."
                }
                val details = diagnostic(id, currentStage, errorCode = error)
                Log.e(TAG, "STT_PERMISSION_ERROR: $reason; $details")
                finishRecognition(id)
                showDiagnostic("STT: $reason $details")
                return
            }
            val reason = when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "Ошибка аудиозаписи."
                SpeechRecognizer.ERROR_CLIENT -> "Внутренняя ошибка клиента распознавания."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет разрешения на микрофон."
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Служба распознавания недоступна по сети."
                SpeechRecognizer.ERROR_NO_MATCH -> "Речь не распознана. Попробуйте ещё раз."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Служба распознавания занята."
                SpeechRecognizer.ERROR_SERVER -> "Внутренняя ошибка сервера распознавания."
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Речь не обнаружена."
                else -> "Неизвестная ошибка распознавания."
            }
            currentStage = "RecognitionListener.onError"
            val details = diagnostic(id, currentStage, errorCode = error)
            Log.e(TAG, "STT_ERROR: $reason; $details")
            if (usingExplicitProvider && !fallbackAttempted && shouldFallbackAfterProviderError(error)) {
                startDefaultFallback(id, "Electroscope RecognitionListener.onError=" + error + " (" + reason + ")")
                return
            }
            finishRecognition(id)
            showDiagnostic("STT: $reason $details")
        }
        override fun onResults(results: Bundle?) {
            if (!isActive(id)) {
                Log.w(TAG, "STALE_CALLBACK_IGNORED: callback=onResults; callbackSessionId=$id; activeSessionId=$activeSessionId")
                return
            }
            Log.i(TAG, "STT_RESULT_ACCEPTED: sessionId=$id; stopRequested=${stopRequestedSessionId == id}")
            currentStage = "onResults received"
            Log.i(TAG, diagnostic(id, currentStage))
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
            val emptyDetails = diagnostic(id, "empty recognition result")
            finishRecognition(id)
            if (!text.isNullOrBlank()) onRecognized(text) else showDiagnostic("STT не вернул текст. $emptyDetails")
        }
        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun findElectroscopeService(): ComponentName? {
        return try {
            val service = context.packageManager.queryIntentServices(
                Intent(RecognitionService.SERVICE_INTERFACE),
                0
            ).firstOrNull { resolveInfo ->
                val info = resolveInfo.serviceInfo
                info != null && info.packageName == ELECTROSCOPE_PACKAGE &&
                    info.name.substringAfterLast('.') == ELECTROSCOPE_CLASS
            }?.serviceInfo ?: run {
                Log.w(TAG, "STT_PROVIDER_NOT_FOUND: $ELECTROSCOPE_PACKAGE/$ELECTROSCOPE_CLASS")
                return null
            }
            if (!service.enabled || !service.applicationInfo.enabled || !service.exported) {
                Log.w(TAG, "STT_PROVIDER_NOT_USABLE: enabled=${service.enabled}; appEnabled=${service.applicationInfo.enabled}; exported=${service.exported}; permission=${service.permission}")
                return null
            }
            Log.i(TAG, "STT_PROVIDER_RESOLVED: package=${service.packageName}; class=${service.name}; exported=${service.exported}; permission=${service.permission}")
            ComponentName(service.packageName, service.name)
        } catch (e: Exception) {
            Log.e(TAG, "STT_PROVIDER_QUERY_FAILED: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    private fun createRecognitionIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOfflineRecognition)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }

    private fun shouldFallbackAfterProviderError(error: Int): Boolean = when (error) {
        SpeechRecognizer.ERROR_CLIENT,
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
        SpeechRecognizer.ERROR_SERVER -> true
        else -> false
    }

    private fun startDefaultFallback(id: Int, reason: String) {
        if (!isActive(id) || fallbackAttempted) return
        fallbackAttempted = true
        usingExplicitProvider = false
        try {
            recognizer?.let {
                try { it.cancel() } catch (_: Exception) { }
                try { it.destroy() } catch (_: Exception) { }
            }
            recognizer = null
            selectedProviderLabel = "system-default (fallback)"
            providerDescription += "; providerFallback=system-default; fallbackReason=$reason"
            currentStage = "fallback: creating system-default recognizer"
            publishDiagnostic("Electroscope недоступен; пробуем системную службу один раз")
            Log.w(TAG, diagnostic(id, currentStage))
            recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer?.setRecognitionListener(createListener(id))
            currentStage = "fallback startListening(); waiting for onReadyForSpeech()"
            scheduleWatchdog(id, START_TIMEOUT_MS, "системная резервная служба не подтвердила запуск")
            recognizer?.startListening(createRecognitionIntent())
        } catch (e: Exception) {
            val details = diagnostic(id, currentStage, exception = e)
            finishRecognition(id)
            showDiagnostic("Не запустилась ни Electroscope, ни системная резервная служба. $details")
        }
    }
    private fun describeProvider(onDevice: Boolean): String {
        val resolvedPackage = try {
            context.packageManager.resolveService(
                Intent(RecognitionService.SERVICE_INTERFACE),
                PackageManager.MATCH_DEFAULT_ONLY
            )?.serviceInfo?.packageName
        } catch (_: Exception) { null }
        val candidates = try {
            context.packageManager.queryIntentServices(
                Intent(RecognitionService.SERVICE_INTERFACE),
                0 // Include matching services without CATEGORY_DEFAULT as well.
            ).mapNotNull { resolveInfo ->
                resolveInfo.serviceInfo?.let { service ->
                    "${service.packageName}/${service.name.substringAfterLast('.')}"
                }
            }.distinct().sorted().joinToString(", ")
        } catch (_: Exception) { "query failed" }
        val mode = if (onDevice) "on-device" else "system"
        return "mode=$mode; onDeviceAvailable=$onDevice; EXTRA_PREFER_OFFLINE=$preferOfflineRecognition; " +
            "resolvedServiceCandidate=${resolvedPackage ?: "unknown"}; " +
            "recognitionServices=${candidates.ifBlank { "none listed" }}"
    }

    private fun diagnostic(
        id: Int,
        stage: String,
        errorCode: Int? = null,
        exception: Exception? = null
    ): String {
        val code = errorCode?.toString() ?: "n/a"
        val exceptionInfo = exception?.let {
            "; exception=${it.javaClass.simpleName}: ${it.message ?: "no message"}"
        } ?: ""
        return "sessionId=$id; stage=$stage; errorCode=$code; $providerDescription$exceptionInfo"
    }

    private fun showDiagnostic(message: String) {
        Log.e(TAG, message)
        publishDiagnostic(message)
        showMessage(message)
    }

    private fun publishDiagnostic(status: String) {
        onDiagnosticChanged("$status\n$providerDescription")
    }

    private fun isActive(id: Int) = activeSessionId == id

    private fun scheduleWatchdog(id: Int?, delay: Long, reason: String) {
        if (id == null || !isActive(id)) return
        watchdog?.let(handler::removeCallbacks)
        val task = Runnable {
            if (!isActive(id)) return@Runnable
            currentStage = "watchdog timeout: $reason"
            val timeoutStage = currentStage
            val details = diagnostic(id, timeoutStage)
            Log.e(TAG, "STT_TIMEOUT: $details")
            if (usingExplicitProvider && !fallbackAttempted &&
                timeoutStage.contains("служба не подтвердила запуск")) {
                startDefaultFallback(id, "Electroscope startup timeout: $reason")
                return@Runnable
            }
            publishDiagnostic("Тайм-аут запуска/распознавания")
            finishRecognition(id)
            showMessage(timeoutSummary(id, timeoutStage))
        }
        watchdog = task
        handler.postDelayed(task, delay)
    }

    private fun timeoutSummary(id: Int, timeoutStage: String): String {
        val mode = Regex("mode=([^;]+)").find(providerDescription)
            ?.groupValues?.get(1) ?: "unknown"
        val serviceCandidate = Regex("resolvedServiceCandidate=([^;]+)").find(providerDescription)
            ?.groupValues?.get(1) ?: "unknown"
        val serviceName = serviceCandidate.substringAfterLast('.').ifBlank { "unknown" }
        val shortService = if (serviceName.length > 18) serviceName.take(15) + "..." else serviceName
        val offline = if (preferOfflineRecognition) 1 else 0
        val serviceInventory = Regex("recognitionServices=([^;]+)")
            .find(providerDescription)?.groupValues?.get(1) ?: "unknown"
        val shortInventory = if (serviceInventory.length > 96) {
            serviceInventory.take(93) + "..."
        } else serviceInventory
        val stage = when {
            timeoutStage.contains("служба не подтвердила запуск") -> "ready"
            timeoutStage.contains("ожидание результата после остановки") -> "stop"
            timeoutStage.contains("после окончания речи") -> "result"
            else -> timeoutStage.removePrefix("watchdog timeout: ").take(12)
        }
        // Keep the most useful fields at the start; long package names are capped for short Huawei Toasts.
        return "STT#$id mode=$mode offline=$offline stage=$stage svc=$shortService services=$shortInventory"
    }

    private fun finishRecognition(expectedId: Int? = activeSessionId) {
        if (expectedId != null && activeSessionId != expectedId) return
        watchdog?.let(handler::removeCallbacks)
        watchdog = null
        activeSessionId = null
        stopRequestedSessionId = null
        currentStage = "idle"
        Log.i(TAG, "STT_SESSION_INVALIDATED: completedSessionId=$expectedId; nextSessionId=${sessionCounter + 1}")
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) { /* Service may already have released its session. */ }
        recognizer = null
        onVoiceStateChanged(VoiceUiState.IDLE)
        Log.i(TAG, "STT_STATE: IDLE; completedSessionId=$expectedId")
    }

    private fun showMessage(message: String) { Toast.makeText(context, message, Toast.LENGTH_LONG).show() }

    fun destroy() {
        finishRecognition()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        ttsReady = false
    }

    private companion object {
        const val TAG = "IvanAI.STT"
        const val ELECTROSCOPE_PACKAGE = "ru.mail.search.electroscope"
        const val ELECTROSCOPE_CLASS = "ElectroscopeRecognitionService"
        const val START_TIMEOUT_MS = 15_000L
        const val SESSION_TIMEOUT_MS = 90_000L
        const val STOP_TIMEOUT_MS = 15_000L

        // Prevent repeated calls to a provider that explicitly rejected microphone access.
        // The block lasts for the current app process; a process restart permits a fresh probe.
        @Volatile
        var electroscopeRejectedForProcess: Boolean = false
    }
}
