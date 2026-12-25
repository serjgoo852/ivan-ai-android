package com.ivan.ai.ui

/** Platform-independent voice descriptor used for deterministic fallback tests. */
data class TtsVoiceOption(val id: String, val languageTag: String, val displayName: String)

object TtsVoiceSelection {
    fun russianVoices(voices: List<TtsVoiceOption>): List<TtsVoiceOption> =
        voices.filter { it.id.isNotBlank() && it.languageTag.substringBefore('-').equals("ru", true) }
            .distinctBy { it.id }
            .sortedBy { it.displayName.lowercase() }

    fun resolve(requestedId: String?, available: List<TtsVoiceOption>): TtsVoiceOption? {
        val russian = russianVoices(available)
        return russian.firstOrNull { it.id == requestedId } ?: russian.firstOrNull()
    }
}
