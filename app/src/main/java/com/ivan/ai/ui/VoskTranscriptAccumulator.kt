package com.ivan.ai.ui

import java.util.Locale

/**
 * Joins Vosk utterance callbacks without repeating cumulative hypotheses.
 * Vosk can report a growing phrase through onResult and repeat it in onFinalResult.
 */
class VoskTranscriptAccumulator {
    private var transcript = ""

    @Synchronized
    fun append(segment: String): String {
        val next = segment.trim().replace(Regex("\\s+"), " ")
        if (next.isBlank()) return transcript
        if (transcript.isBlank()) {
            transcript = next
            return transcript
        }

        val currentWords = transcript.split(' ')
        val nextWords = next.split(' ')
        val currentKey = currentWords.map(::key)
        val nextKey = nextWords.map(::key)

        if (nextKey == currentKey || currentKey.size >= nextKey.size && currentKey.takeLast(nextKey.size) == nextKey) {
            return transcript
        }
        if (nextKey.size >= currentKey.size && nextKey.take(currentKey.size) == currentKey) {
            transcript = next
            return transcript
        }

        val overlap = (minOf(currentKey.size, nextKey.size) downTo 1)
            .firstOrNull { count ->
                currentKey.takeLast(count) == nextKey.take(count)
            } ?: 0
        transcript = (currentWords + nextWords.drop(overlap)).joinToString(" ")
        return transcript
    }

    @Synchronized
    fun snapshot(): String = transcript

    @Synchronized
    fun clear() {
        transcript = ""
    }

    private fun key(word: String): String = word.lowercase(Locale.ROOT).replace('ё', 'е')
}
