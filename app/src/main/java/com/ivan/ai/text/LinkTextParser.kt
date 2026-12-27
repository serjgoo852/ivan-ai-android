package com.ivan.ai.text

import java.net.URI
import java.util.Locale

/**
 * Parses displayable HTTP(S) links from assistant text without Android dependencies.
 *
 * Markdown links are rendered as their title; raw URLs remain visible. Link ranges
 * refer to [ParsedLinkText.text] and use an exclusive end offset.
 */
object LinkTextParser {
    fun parse(source: String): ParsedLinkText {
        if (source.isEmpty()) return ParsedLinkText("", emptyList())

        val display = StringBuilder(source.length)
        val links = mutableListOf<ParsedTextLink>()
        var index = 0

        while (index < source.length) {
            val markdown = parseMarkdownLinkAt(source, index)
            if (markdown != null) {
                val title = unescapeMarkdownTitle(markdown.title).ifEmpty { markdown.url }
                val start = display.length
                display.append(title)
                links += ParsedTextLink(start, display.length, markdown.url)
                index = markdown.endExclusive
                continue
            }

            val raw = parseRawUrlAt(source, index)
            if (raw != null) {
                val start = display.length
                display.append(raw.url)
                links += ParsedTextLink(start, display.length, raw.url)
                index = raw.endExclusive
                continue
            }

            display.append(source[index])
            index++
        }

        return stripBoldMarkers(display.toString(), links)
    }


    /** Remove paired emphasis delimiters, keeping link offsets and literal multiplication. */
    private fun stripBoldMarkers(text: String, links: List<ParsedTextLink>): ParsedLinkText {
        if ('*' !in text) return ParsedLinkText(text, links)
        val removed = BooleanArray(text.length)
        fun inRawUrl(i: Int): Boolean = links.any {
            i >= it.start && i < it.endExclusive &&
                text.substring(it.start, it.endExclusive) == it.url
        }
        var index = 0
        while (index < text.length) {
            if (text[index] != '*' || inRawUrl(index) ||
                (index > 0 && (text[index - 1].isLetterOrDigit() ||
                    text[index - 1] == '\\' || text[index - 1] == '*'))) {
                index++
                continue
            }
            val width = if (index + 1 < text.length && text[index + 1] == '*') 2 else 1
            val content = index + width
            if (content >= text.length || text[content].isWhitespace() || text[content] == '*') {
                index += width
                continue
            }
            var closing = content
            var found = false
            while (closing < text.length && text[closing] != '\n') {
                if (text[closing] == '*' && !inRawUrl(closing)) {
                    val after = closing + width
                    val matches = after <= text.length &&
                        text.regionMatches(closing, "*".repeat(width), 0, width) &&
                        (after == text.length || text[after] != '*') &&
                        text[closing - 1] != '\\' && !text[closing - 1].isWhitespace() &&
                        (after == text.length || !text[after].isLetterOrDigit())
                    if (matches) {
                        for (i in index until content) removed[i] = true
                        for (i in closing until after) removed[i] = true
                        index = after
                        found = true
                    }
                    break
                }
                closing++
            }
            if (!found) index += width
        }

        if (removed.none { it }) return ParsedLinkText(text, links)
        val clean = StringBuilder(text.length)
        val offsets = IntArray(text.length + 1)
        for (i in text.indices) {
            offsets[i] = clean.length
            if (!removed[i]) clean.append(text[i])
        }
        offsets[text.length] = clean.length
        val remappedLinks = links.map { link ->
            ParsedTextLink(offsets[link.start], offsets[link.endExclusive], link.url)
        }
        return ParsedLinkText(clean.toString(), remappedLinks)
    }

    private data class MarkdownMatch(
        val title: String,
        val url: String,
        val endExclusive: Int
    )

    private data class RawUrlMatch(
        val url: String,
        val endExclusive: Int
    )

    private fun parseMarkdownLinkAt(source: String, start: Int): MarkdownMatch? {
        if (source[start] != '[') return null

        var closeBracket = start + 1
        while (closeBracket < source.length) {
            if (source[closeBracket] == '\\') {
                closeBracket += 2
                continue
            }
            if (source[closeBracket] == ']') break
            closeBracket++
        }
        if (closeBracket >= source.length || closeBracket + 1 >= source.length ||
            source[closeBracket + 1] != '('
        ) return null

        val closeParen = source.indexOf(')', closeBracket + 2)
        if (closeParen < 0) return null

        val url = source.substring(closeBracket + 2, closeParen)
        if (!isSafeHttpUrl(url)) return null

        return MarkdownMatch(
            title = source.substring(start + 1, closeBracket),
            url = url,
            endExclusive = closeParen + 1
        )
    }

    private fun parseRawUrlAt(source: String, start: Int): RawUrlMatch? {
        val hasHttp = source.regionMatches(start, "http://", 0, 7, ignoreCase = true)
        val hasHttps = source.regionMatches(start, "https://", 0, 8, ignoreCase = true)
        if (!hasHttp && !hasHttps) return null

        var end = start
        while (end < source.length) {
            val char = source[end]
            if (char.isWhitespace() || char == '<' || char == '>' ||
                char == '"' || char == '\''
            ) break
            end++
        }

        var trimmedEnd = end
        var changed: Boolean
        do {
            val before = trimmedEnd
            while (trimmedEnd > start && source[trimmedEnd - 1] in TRAILING_PUNCTUATION) {
                trimmedEnd--
            }
            while (trimmedEnd > start && source[trimmedEnd - 1] in CLOSING_DELIMITERS) {
                val candidate = source.substring(start, trimmedEnd)
                val closing = candidate.last()
                val opening = when (closing) {
                    ')' -> '('
                    ']' -> '['
                    '}' -> '{'
                    else -> break
                }
                if (candidate.count { it == closing } <= candidate.count { it == opening }) break
                trimmedEnd--
            }
            changed = trimmedEnd != before
        } while (changed)

        if (trimmedEnd <= start) return null
        val url = source.substring(start, trimmedEnd)
        if (!isSafeHttpUrl(url)) return null
        return RawUrlMatch(url, trimmedEnd)
    }

    private fun isSafeHttpUrl(value: String): Boolean {
        if (value.isBlank() || value.any { it.isWhitespace() || it.isISOControl() }) return false
        return runCatching {
            val uri = URI(value)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            scheme in ALLOWED_SCHEMES &&
                !uri.host.isNullOrBlank() &&
                (uri.port == -1 || uri.port in 0..65535)
        }.getOrDefault(false)
    }

    private fun unescapeMarkdownTitle(value: String): String {
        val result = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            if (value[index] == '\\' && index + 1 < value.length &&
                value[index + 1] in ESCAPABLE_TITLE_CHARACTERS
            ) {
                result.append(value[index + 1])
                index += 2
            } else {
                result.append(value[index])
                index++
            }
        }
        return result.toString()
    }

    private val ALLOWED_SCHEMES = setOf("http", "https")
    private val ESCAPABLE_TITLE_CHARACTERS = setOf('\\', '[', ']', '(', ')')
    private val TRAILING_PUNCTUATION = setOf('.', ',', '!', '?', ';', ':')
    private val CLOSING_DELIMITERS = setOf(')', ']', '}')
}

data class ParsedLinkText(
    val text: String,
    val links: List<ParsedTextLink>
)

data class ParsedTextLink(
    val start: Int,
    val endExclusive: Int,
    val url: String
)
