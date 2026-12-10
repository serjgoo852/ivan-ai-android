package com.ivan.ai.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Short, user-initiated Russian speech input and reply playback.
 * Uses Android's installed recognition service and the system-default TTS engine
 * (RHVoice when the user has selected it as the preferred engine).
 */
class VoiceController(
    private val context: Context,
    private val onRecognized: (String) -> Unit,
    private val onListeningChanged: (Boolean) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var speechEnabled = true
    private var ttsReady = false

    init {
        textToSpeech = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val languageStatus = textToSpeech?.setLanguage(Locale("ru", "RU"))
                ttsReady = languageStatus != TextToSpeech.LANG_MISSING_DATA &&
                    languageStatus != TextToSpeech.LANG_NOT_SUPPORTED
                if (!ttsReady) {
                    showMessage("Русский голос TTS не найден. Проверьте движок озвучивания.")
                }
            } else {
                ttsReady = false
                showMessage("Не удалось запустить синтез речи.")
            }
        }
    }

    fun setSpeechEnabled(enabled: Boolean) {
        speechEnabled = enabled
        if (!enabled) textToSpeech?.stop()
    }

    fun speak(text: String) {
        if (!speechEnabled || !ttsReady || text.isBlank()) return
        textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ivan_reply")
    }

    fun toggleListening() {
        if (recognizer != null) {
            try {
                recognizer?.stopListening()
            } catch (_: Exception) {
                finishRecognition()
            }
            return
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            showMessage("Нет разрешения на микрофон. Откройте Иван AI и разрешите доступ.")
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            showMessage("На телефоне не найден системный сервис распознавания речи.")
            return
        }

        try {
            recognizer = if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            ) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            recognizer?.setRecognitionListener(listener)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            onListeningChanged(true)
            recognizer?.startListening(intent)
        } catch (_: SecurityException) {
            finishRecognition()
            showMessage("Android запретил доступ к микрофону.")
        } catch (_: Exception) {
            finishRecognition()
            showMessage("Не удалось запустить распознавание речи.")
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            onListeningChanged(true)
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit

        override fun onError(error: Int) {
            finishRecognition()
            val message = when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "Ошибка аудиозаписи."
                SpeechRecognizer.ERROR_CLIENT -> "Сбой службы распознавания."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет разрешения на микрофон."
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Служба распознавания недоступна по сети."
                SpeechRecognizer.ERROR_NO_MATCH -> "Речь не распознана. Попробуйте ещё раз."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Распознавание уже выполняется."
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Речь не обнаружена."
                else -> "Ошибка распознавания речи ($error)."
            }
            showMessage(message)
        }

        override fun onResults(results: Bundle?) {
            val recognized = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
            finishRecognition()
            if (!recognized.isNullOrBlank()) {
                onRecognized(recognized)
            } else {
                showMessage("Не удалось распознать фразу.")
            }
        }

        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun finishRecognition() {
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
            // The recognition service may already have released its session.
        }
        recognizer = null
        onListeningChanged(false)
    }

    private fun showMessage(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    fun destroy() {
        finishRecognition()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        ttsReady = false
    }
}
