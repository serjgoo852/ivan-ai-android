package com.ivan.ai.ui

import java.util.Locale

/**
 * Recognizes explicit Russian requests to open the camera from a completed Vosk utterance.
 * This intentionally does not treat an ordinary mention of a camera as a command.
 */
object CameraVoiceCommand {
    private val cameraPrefixes = listOf("камер", "видеокамер")
    private val actionTokens = setOf(
        "включи", "включить", "включим", "включите",
        "открой", "открыть", "откроем", "откройте",
        "запусти", "запустить", "запустим", "запустите",
        "покажи", "показать", "покажем",
        "активируй", "активировать"
    )

    fun isOpenCameraCommand(text: String): Boolean {
        if (text.isBlank()) return false

        val tokens = text.lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .split(Regex("""[^\p{L}\p{N}]+"""))
            .filter { it.isNotBlank() }

        val hasCameraToken = tokens.any { token ->
            cameraPrefixes.any(token::startsWith)
        }
        val hasActionToken = tokens.any { it in actionTokens }

        return hasCameraToken && hasActionToken
    }
}
