package com.ivan.ai.ui

/**
 * Converts Markdown-like model output into plain text suitable for Android TTS.
 * Formatting markers are removed while their readable content is retained.
 */
internal object TtsTextSanitizer {
    fun clean(source: String): String {
        var text = source
        text = text.replace(Regex("(?s)\\x60{3,}[^\\n]*\\n?(.*?)\\x60{3,}"), "$1")
        text = text.replace(Regex("!\\[([^]]*)\\]\\([^)]*\\)"), "$1")
        text = text.replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1")
        text = text.replace(Regex("\\x60([^\\x60]+)\\x60"), "$1")
        text = text.replace(Regex("(?m)^\\s{0,3}#{1,6}\\s*"), "")
        text = text.replace(Regex("(?m)^\\s*>\\s?"), "")
        text = text.replace(Regex("(?m)^\\s*(?:[-+*]|\\d+[.)])\\s+"), "")
        text = text.replace(Regex("(?m)^\\s*(?:[-*_]\\s*){3,}$"), "")
        text = text.replace(Regex("<[^>]+>"), " ")
        text = text.replace(Regex("https?://\\S+"), "")
        text = text.replace(Regex("[*_~#|]"), "")
        text = text.replace(Regex("[ \\t\\x0B\\f]+"), " ")
        text = text.replace(Regex(" *\\n *"), "\n")
        text = text.replace(Regex("\\n{3,}"), "\n\n")
        return TtsPhoneNumberFormatter.format(text.trim())
    }
}
