package com.ivan.ai.ui
import android.Manifest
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
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.util.Locale

class VoiceController(private val context: Context, private val onRecognized: (String) -> Unit, private val onListeningChanged: (Boolean) -> Unit) {
    private var recognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var speechEnabled = true
    private var ttsReady = false
    private val handler = Handler(Looper.getMainLooper())
    private var watchdog: Runnable? = null
    private var sessionCounter = 0
    private var activeSessionId: Int? = null
    private var stopRequestedSessionId: Int? = null
    private var providerDescription = "служба не определена"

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
        if (recognizer != null) {
            val currentId = activeSessionId
            if (currentId != null && stopRequestedSessionId != currentId) {
                try {
                    recognizer?.stopListening()
                    // stopListening may trigger a terminal callback immediately; do not resurrect its stop marker.
                    if (isActive(currentId)) {
                        stopRequestedSessionId = currentId
                        onListeningChanged(false)
                        scheduleWatchdog(currentId, STOP_TIMEOUT_MS, "ожидание результата после остановки")
                    }
                } catch (e: Exception) {
                    finishRecognition(currentId)
                    showMessage("Не удалось остановить STT (" + e.javaClass.simpleName + "). " + providerDescription)
                }
                return
            }
            // A second tap cancels a stop that received no terminal callback and starts a fresh session.
            finishRecognition(currentId)
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showMessage("Нет разрешения на микрофон. Откройте Иван AI и разрешите доступ.")
            return
        }
        providerDescription = describeProvider()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            showMessage("STT недоступен: Android не нашёл службу распознавания. " + providerDescription)
            return
        }
        val id = ++sessionCounter
        activeSessionId = id
        try {
            val onDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            recognizer = if (onDevice) {
                providerDescription = "режим: локальный on-device распознаватель; " + describeProvider()
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                providerDescription = "режим: системный распознаватель; " + describeProvider()
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            recognizer?.setRecognitionListener(createListener(id))
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            scheduleWatchdog(id, START_TIMEOUT_MS, "служба не подтвердила запуск")
            recognizer?.startListening(intent)
        } catch (e: SecurityException) {
            finishRecognition(id)
            showMessage("Android запретил запуск STT (" + e.javaClass.simpleName + "). " + providerDescription)
        } catch (e: Exception) {
            finishRecognition(id)
            val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            showMessage("Сбой запуска STT: " + reason + ". " + providerDescription)
        }
    }

    private fun createListener(id: Int) = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!isActive(id) || stopRequestedSessionId == id) return
            // Show the listening ring only after the recognition service confirms readiness.
            onListeningChanged(true)
            scheduleWatchdog(id, SESSION_TIMEOUT_MS, "нет завершающего ответа службы")
        }
        override fun onBeginningOfSpeech() {
            if (isActive(id) && stopRequestedSessionId != id) scheduleWatchdog(id, SESSION_TIMEOUT_MS, "превышено максимальное время распознавания")
        }
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() {
            if (isActive(id)) scheduleWatchdog(id, STOP_TIMEOUT_MS, "служба не вернула результат после окончания речи")
        }
        override fun onError(error: Int) {
            if (!isActive(id)) return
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
            finishRecognition(id)
            showMessage("STT: " + reason + " Код ошибки: " + error + ". " + providerDescription)
        }
        override fun onResults(results: Bundle?) {
            if (!isActive(id)) return
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
            finishRecognition(id)
            if (!text.isNullOrBlank()) onRecognized(text) else showMessage("STT не вернул текст. " + providerDescription)
        }
        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun describeProvider(): String {
        val pkg = try {
            context.packageManager.resolveService(Intent(RecognitionService.SERVICE_INTERFACE), PackageManager.MATCH_DEFAULT_ONLY)?.serviceInfo?.packageName
        } catch (_: Exception) { null }
        return pkg?.let { "обнаруженная системная служба: " + it } ?: "пакет системной службы определить не удалось"
    }

    private fun isActive(id: Int) = activeSessionId == id

    private fun scheduleWatchdog(id: Int?, delay: Long, reason: String) {
        if (id == null || !isActive(id)) return
        watchdog?.let(handler::removeCallbacks)
        val task = Runnable {
            if (!isActive(id)) return@Runnable
            finishRecognition(id)
            showMessage("STT остановлен по тайм-ауту: " + reason + ". " + providerDescription)
        }
        watchdog = task
        handler.postDelayed(task, delay)
    }

    private fun finishRecognition(expectedId: Int? = activeSessionId) {
        if (expectedId != null && activeSessionId != expectedId) return
        watchdog?.let(handler::removeCallbacks)
        watchdog = null
        activeSessionId = null
        stopRequestedSessionId = null
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) { /* Service may already have released its session. */ }
        recognizer = null
        onListeningChanged(false)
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
        const val START_TIMEOUT_MS = 15_000L
        const val SESSION_TIMEOUT_MS = 90_000L
        const val STOP_TIMEOUT_MS = 15_000L
    }
}
