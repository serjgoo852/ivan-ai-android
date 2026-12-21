package com.ivan.ai.ui

import java.util.Locale

/**
 * Recognizes explicit Russian requests to open the camera from a completed Vosk utterance.
 * This intentionally does not treat an ordinary mention of a camera as a command.
 */
object CameraVoiceCommand {
    private val cameraPattern = Regex("""\b(?:видеокамер|камер)\p{L}*\b""")
    private val actionPattern = Regex(
        """\b(?:включи|включить|включим|включите|открой|открыть|откроем|откройте|запусти|запустить|запустим|запустите|покажи|показать|покажем|активируй|активировать)\b"""
    )

    fun isOpenCameraCommand(text: String): Boolean {
        if (text.isBlank()) return false
        val normalized = text.lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
            .trim()
        return cameraPattern.containsMatchIn(normalized) &&
            actionPattern.containsMatchIn(normalized)
    }
}
