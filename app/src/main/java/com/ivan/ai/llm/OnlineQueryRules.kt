package com.ivan.ai.llm

import java.net.URI
import java.time.LocalDate

/**
 * Pure request/response rules used by OnlineContextProvider and JVM unit tests.
 * No Android APIs or network access belong in this class.
 */
internal object OnlineQueryRules {
    private val linkRequestPattern = Regex(
        """(?iu)(?<![\p{L}])(?:дай(?:те)?(?:\s+мне)?\s+)?(?:официальную\s+)?ссылк[ауи]?\s+на(?![\p{L}])"""
    )
    private val tomorrowPattern = Regex(
        """(?iu)(?<![\p{L}])завтра(?![\p{L}])"""
    )

    fun isLinkRequest(prompt: String): Boolean =
        linkRequestPattern.containsMatchIn(prompt)

    fun isTomorrowRequest(prompt: String): Boolean =
        tomorrowPattern.containsMatchIn(prompt)

    private data class OfficialSite(val domain: String, val title: String, val aliases: Regex)

    private val officialSites = listOf(
        OfficialSite("ok.ru", "Одноклассники", Regex("""(?iu)(?<![\p{L}])(?:одноклассник\p{L}*|ok\.ru)(?![\p{L}])""")),
        OfficialSite("github.com", "GitHub", Regex("""(?iu)(?<![\p{L}])(?:github|гитхаб)(?![\p{L}])""")),
        OfficialSite("vk.com", "ВКонтакте", Regex("""(?iu)(?<![\p{L}])(?:вконтакт\p{L}*|вк|vk\.com)(?![\p{L}])""")),
        OfficialSite("youtube.com", "YouTube", Regex("""(?iu)(?<![\p{L}])(?:youtube|ютуб)(?![\p{L}])""")),
        OfficialSite("t.me", "Telegram", Regex("""(?iu)(?<![\p{L}])(?:telegram|телеграм\p{L}*)(?![\p{L}])""")),
        OfficialSite("whatsapp.com", "WhatsApp", Regex("""(?iu)(?<![\p{L}])(?:whatsapp|ватсап|вотсап)(?![\p{L}])""")),
        OfficialSite("google.com", "Google", Regex("""(?iu)(?<![\p{L}])(?:google|гугл)(?![\p{L}])""")),
        OfficialSite("yandex.ru", "Яндекс", Regex("""(?iu)(?<![\p{L}])(?:яндекс|yandex)(?![\p{L}])""")),
        OfficialSite("mail.ru", "Mail.ru", Regex("""(?iu)(?<![\p{L}])(?:mail\.ru|майл\.ру)(?![\p{L}])""")),
        OfficialSite("wikipedia.org", "Википедия", Regex("""(?iu)(?<![\p{L}])(?:википеди\p{L}*|wikipedia)(?![\p{L}])""")),
        OfficialSite("rutube.ru", "RUTUBE", Regex("""(?iu)(?<![\p{L}])(?:rutube|рутуб)(?![\p{L}])""")),
        OfficialSite("microsoft.com", "Microsoft", Regex("""(?iu)(?<![\p{L}])(?:microsoft|майкрософт)(?![\p{L}])""")),
        OfficialSite("apple.com", "Apple", Regex("""(?iu)(?<![\p{L}])(?:apple|эппл)(?![\p{L}])""")),
        OfficialSite("openai.com", "OpenAI", Regex("""(?iu)(?<![\p{L}])(?:openai|open ai|чатгпт|chatgpt)(?![\p{L}])"""))
    )

    fun officialSiteLink(prompt: String): String? {
        val site = officialSites.firstOrNull { it.aliases.containsMatchIn(prompt) } ?: return null
        return formatMarkdownLink(site.title, "https://\${site.domain}/")
    }

    fun linkSearchQuery(prompt: String): String {
        val query = prompt.trim()
            .replace(
                Regex("""(?iu)^\s*(?:пожалуйста\s*)?(?:дай(?:те)?(?:\s+мне)?\s+)?(?:официальную\s+)?ссылк[ауи]?\s+на\s*"""),
                ""
            )
            .trim()
            .trimEnd('.', ',', '!', '?', ';', ':')
        val target = query.ifBlank { prompt.trim() }
        return if (Regex("""(?iu)официальн\w*\s+(?:сайт|ссылк)""").containsMatchIn(target)) {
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
        val safeTitle = title.replace(Regex("""[\r\n]+"""), " ")
            .replace("\\", "\\\\")
            .replace("[", "\\[").replace("]", "\\]")
            .replace("(", "\\(").replace(")", "\\)")
            .trim()
            .ifBlank { "Открыть ссылку" }
        val safeUrl = url.replace("(", "%28").replace(")", "%29")
        return "[$safeTitle]($safeUrl)"
    }
}
