package com.ivan.ai.llm

import java.net.URI
import java.time.LocalDate

/**
 * Pure request/response rules used by OnlineContextProvider and JVM unit tests.
 * No Android APIs or network access belong in this class.
 */
internal object OnlineQueryRules {
    private val linkRequestPattern = Regex(
        """(?iu)(?<![\p{L}])(?:дай(?:те)?(?:\s+мне)?\s+)?(?:официальную\s+)?ссылк[ауи]?(?:\s+на)?(?![\p{L}])"""
    )
    private val tomorrowPattern = Regex(
        """(?iu)(?<![\p{L}])завтра(?![\p{L}])"""
    )

    fun isLinkRequest(prompt: String): Boolean =
        linkRequestPattern.containsMatchIn(prompt)

    fun isTomorrowRequest(prompt: String): Boolean =
        tomorrowPattern.containsMatchIn(prompt)

    fun isContactRequest(prompt: String): Boolean {
        val hasPlace = Regex(
            """(?iu)(?<![\p{L}])(?:в|во|на|по)\s+(?:городе|районе|селе|пос[её]лке|деревне|крае)?\s*[\p{L}][\p{L}-]+"""
        ).containsMatchIn(prompt)
        val service = Regex(
            """(?iu)(?:цирк\p{L}*|скор\p{L}*(?:\s+медицин\p{L}*)?\s+помощ\p{L}*|фссп|пристав\p{L}*|больниц\p{L}*|поликлиник\p{L}*|полици\p{L}*|мфц|аптек\p{L}*|вокзал\p{L}*|аэропорт\p{L}*)"""
        ).containsMatchIn(prompt)
        val explicit = Regex(
            """(?iu)(?<![\p{L}])(?:телефон\p{L}*|номер(?:\s+телефона)?|контакт\p{L}*|адрес|регистратур\p{L}*|график\s+работ\p{L}*|часы\s+работ\p{L}*|вызвать\s+скорую)(?![\p{L}])"""
        ).containsMatchIn(prompt)
        return hasPlace && (service || explicit)
    }

    fun contactPlace(prompt: String): String? {
        if (Regex("""(?iu)владимиро[- ]александровск""").containsMatchIn(prompt)) {
            return "село Владимиро-Александровское, Партизанский район, Приморский край, Россия"
        }
        if (Regex("""(?iu)хабаровск(?:ий|ом)?(?:\s+кра(?:й|е))?""").containsMatchIn(prompt)) {
            return "Хабаровский край, Россия"
        }
        if (Regex("""(?iu)находк""").containsMatchIn(prompt)) {
            return "Находка, Приморский край, Россия"
        }
        val match = Regex(
            """(?iu)(?:в|во|для)\s+(?:селе|пос[её]лке|городе|деревне)?\s*([\p{L}][\p{L}-]+(?:\s+[\p{L}-]+){0,2})"""
        ).findAll(prompt).lastOrNull()?.groupValues?.get(1) ?: return null
        val region = when {
            Regex("""(?iu)хабаровск""").containsMatchIn(prompt) -> "Хабаровский край"
            Regex("""(?iu)приморск(?:ий|ом)?\s+кра(?:й|е)""").containsMatchIn(prompt) -> "Приморский край"
            else -> null
        }
        return listOfNotNull(match, region, "Россия").joinToString(", ")
    }

    fun officialLocalContactContext(prompt: String): String? {
        if (!isContactRequest(prompt)) return null
        if (Regex("""(?iu)скор\p{L}*\s+(?:медицин\p{L}*\s+)?помощ\p{L}*""").containsMatchIn(prompt)) {
            return "ПРЯМОЙ НОМЕР ВЫЗОВА СКОРОЙ МЕДИЦИНСКОЙ ПОМОЩИ В РОССИИ: " +
                "103 — с мобильного телефона; 112 — единый номер экстренных служб. " +
                "Это номера вызова скорой, а не телефон отдельной подстанции в Находке. " +
                "Источник: https://mchs.gov.ru/deyatelnost/bezopasnost-grazhdan/kak-pravilno-vyzvat-skoruyu_5. " +
                "Не выдумывай местный номер подстанции."
        }
        if (Regex("""(?iu)цирк""").containsMatchIn(prompt) &&
            Regex("""(?iu)хабаровск""").containsMatchIn(prompt)
        ) {
            return "ПРЯМЫЕ КОНТАКТЫ ХАБАРОВСКОГО КРАЕВОГО ЦИРКА: " +
                "адрес: 680045, Хабаровск, ул. Краснореченская, 102; " +
                "касса: +7 (4212) 30-77-27 (на официальной странице отмечена как временно не работающая); " +
                "справочная: +7 (962) 223-88-83 — этот же номер указан для звонка вместо кассы; " +
                "email: circuskhb@mail.ru. " +
                "Источник: https://knotok.ru/circus/contacts/. " +
                "Уточни актуальность режима работы по телефону; не выдавай временно не работающий номер кассы за доступный."
        }
        return null
    }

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
        OfficialSite("openai.com", "OpenAI", Regex("""(?iu)(?<![\p{L}])(?:openai|open ai|чатгпт|chatgpt)(?![\p{L}])""")),
        OfficialSite("fssp.gov.ru", "ФССП России", Regex("""(?iu)(?<![\p{L}])(?:фссп|fssp|федеральн\p{L}*\s+служб\p{L}*\s+судебн\p{L}*\s+пристав\p{L}*|служб[аы] судебных приставов)(?![\p{L}])""")),
        OfficialSite("gosuslugi.ru", "Госуслуги", Regex("""(?iu)(?<![\p{L}])госуслуг\p{L}*(?![\p{L}])""")),
        OfficialSite("nalog.gov.ru", "ФНС России", Regex("""(?iu)(?<![\p{L}])(?:фнс|налогов\p{L}* служб\p{L}*|налоговая)(?![\p{L}])""")),
        OfficialSite("мвд.рф", "МВД России", Regex("""(?iu)(?<![\p{L}])мвд(?![\p{L}])""")),
        OfficialSite("sfr.gov.ru", "Социальный фонд России", Regex("""(?iu)(?<![\p{L}])(?:сфр|социальн\p{L}* фонд\p{L}*|пенсионн\p{L}* фонд\p{L}*)(?![\p{L}])""")),
        OfficialSite("гибдд.рф", "ГИБДД", Regex("""(?iu)(?<![\p{L}])(?:гибдд|госавтоинспекц\p{L}*)(?![\p{L}])""")),
        OfficialSite("government.ru", "Правительство России", Regex("""(?iu)(?<![\p{L}])правительств\p{L}* россии(?![\p{L}])"""))
    )

    fun officialSiteLink(prompt: String): String? {
        val site = officialSites.firstOrNull { it.aliases.containsMatchIn(prompt) } ?: return null
        return formatMarkdownLink(site.title, "https://${site.domain}/")
    }

    fun linkSearchQuery(prompt: String): String {
        val query = prompt.trim()
            .replace(
                Regex("""(?iu)^\s*(?:пожалуйста\s*)?(?:дай(?:те)?(?:\s+мне)?\s+)?(?:официальную\s+)?ссылк[ауи]?(?:\s+на)?\s*"""),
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
