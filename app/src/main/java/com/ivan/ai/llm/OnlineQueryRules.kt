package com.ivan.ai.llm

import java.net.URI
import java.time.LocalDate

/**
 * Pure request/response rules used by OnlineContextProvider and JVM unit tests.
 * No Android APIs or network access belong in this class.
 */
internal object OnlineQueryRules {
    private val linkRequestPattern = Regex(
        """(?iu)(?<![\\p{L}])(?:дай(?:те)?(?:\\s+мне)?\\s+)?(?:официальную\\s+)?ссылк[ауи]?\\s+на(?![\\p{L}])"""
    )
    private val tomorrowPattern = Regex(
        """(?iu)(?<![\\p{L}])завтра(?![\\p{L}])"""
    )

    fun isLinkRequest(prompt: String): Boolean =
        linkRequestPattern.containsMatchIn(prompt)

    fun isTomorrowRequest(prompt: String): Boolean =
        tomorrowPattern.containsMatchIn(prompt)

    fun linkSearchQuery(prompt: String): String {
        val query = prompt.trim()
            .replace(
                Regex("""(?iu)^\\s*(?:пожалуйста\\s*)?(?:дай(?:те)?(?:\\s+мне)?\\s+)?(?:официальную\\s+)?ссылк[ауи]?\\s+на\\s*"""),
                ""
            )
            .trim()
            .trimEnd('.', ',', '!', '?', ';', ':')
        val target = query.ifBlank { prompt.trim() }
        return if (Regex("""(?iu)официальн\\w*\\s+(?:сайт|ссылк)""").containsMatchIn(target)) {
            target
        } else {
            "$target официальный сайт"
        }
    }

    fun findForecastIndex(returnedDates: List<String>, expectedDate: String): Int? =
        returnedDates.indexOf(expectedDate).takeIf { it >= 0 }

    fun nextForecastDate(currentDate: String, tomorrow: Boolean): String? =
        runCatching {
            LocalDate.parse(currentDate).plusDays(if (tomorrow) 1 else 0).toString()
        }.getOrNull()

    fun formatMarkdownLink(title: String, rawUrl: String): String? {
        val url = rawUrl.trim()
        val parsed = runCatching { URI(url) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase()
        if (scheme !in setOf("http", "https") || parsed.host.isNullOrBlank()) return null
        val safeTitle = title.replace(Regex("""[\\r\\n]+"""), " ")
            .replace("\\\\", "\\\\\\\\")
            .replace("[", "\\\\[").replace("]", "\\\\]")
            .replace("(", "\\\\(").replace(")", "\\\\)")
            .trim()
            .ifBlank { "Открыть ссылку" }
        val safeUrl = url.replace("(", "%28").replace(")", "%29")
        return "[$safeTitle]($safeUrl)"
    }
}
