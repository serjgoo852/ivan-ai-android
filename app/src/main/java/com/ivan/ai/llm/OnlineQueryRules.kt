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
    private val currentDatePattern = Regex(
        """(?iu)(?<![\p{L}])(?:(?:какой|какое|какая)[\s,.:;!?—-]+сегодня(?:[\s,.:;!?—-]+(?:день|число|дата|месяц|год|недел\p{L}*)){1,5}|сегодняшн\p{L}*[\s,.:;!?—-]+(?:дат\p{L}*|числ\p{L}*)|(?:число|дата|месяц|год)[\s,.:;!?—-]+сегодня|what\s+(?:is\s+)?(?:the\s+)?(?:date|day)\s+(?:is\s+it\s+)?today|what\s+day\s+is\s+it\s+today|today'?s\s+date)(?![\p{L}])"""
    )
    private val currentOfficePattern = Regex(
        """(?iu)(?<![\p{L}])(?:кто\s+(?:сейчас\s+)?(?:президент\p{L}*|премьер(?:-министр)?\p{L}*|глава\s+(?:государства|страны|правительства)|канцлер\p{L}*|монарх\p{L}*)|(?:действующ\p{L}*|нынешн\p{L}*|текущ\p{L}*)\s+(?:президент\p{L}*|премьер(?:-министр)?\p{L}*|канцлер\p{L}*|монарх\p{L}*)|who\s+(?:is\s+)?(?:the\s+)?(?:president|prime\s+minister|head\s+of\s+state|chancellor))(?![\p{L}])"""
    )


    private val imageRequestPattern = Regex(
        """(?iu)^\s*(?:(?:покажи(?:те)?|найди(?:те)?|поищи(?:те)?|нужн[аоы]?|хочу|дай(?:те)?|пришли(?:те)?)\s+(?:мне\s+)?|(?:мне\s+)?(?:нужн[аоы]?|хочу)\s+)?(?:фото(?:граф(?:ия|ию|ии|ий|иями|иях))?|картин(?:ка|ку|ки|ок|ками|ках)|изображени(?:е|я|й|ями|ях))\s*(?:(?::|[-—])\s*|\s+(?:(?:о|об|про|на|с|со)\s+)?)?(.+?)\s*[.!?]*\s*$"""
    )
    private val imageTheoryPattern = Regex(
        """(?iu)(?:^|[^\p{L}])(?:что\s+такое|как|почему|зачем|что|такое|теори\p{L}*|истори\p{L}*|обработк\p{L}*|работа\p{L}*|опиши(?:те)?|описани\p{L}*|анализ\p{L}*|эт(?:а|у|ой|о|от|ого|их)|вложени\p{L}*)(?:$|[^\p{L}])"""
    )

    /**
     * Returns a Yandex Images URL only for an explicit image-search request.
     * Callers with an attachment must pass hasAttachment=true; attachment flows
     * normally disable online search before this classifier is reached.
     */
    fun imageSearchLink(prompt: String, hasAttachment: Boolean = false): String? {
        if (hasAttachment) return null
        val subject = imageRequestPattern.matchEntire(prompt)?.groupValues?.get(1)
            ?.trim()?.trimEnd('.', '!', '?', ',', ';', ':')?.trim() ?: return null
        if (subject.length < 2 || imageTheoryPattern.containsMatchIn(subject) ||
            subject.any { it == '[' || it == ']' || it == '\n' }) return null
        val encoded = java.net.URLEncoder.encode(subject, "UTF-8")
        return "https://yandex.ru/images/search?text=$encoded"
    }

    fun isLinkRequest(prompt: String): Boolean =
        linkRequestPattern.containsMatchIn(prompt)

    fun isCurrentDateRequest(prompt: String): Boolean =
        currentDatePattern.containsMatchIn(prompt)

    fun isCurrentOfficeRequest(prompt: String): Boolean =
        currentOfficePattern.containsMatchIn(prompt)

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
        // A contact lookup may name any organization, not only a fixed list of services.
        // Remove personal-number wording and generic command words before checking for a target.
        val subject = contactSearchSubject(prompt)
        val hasOrganizationTarget = Regex("""(?iu)[\p{L}]{2,}""").findAll(subject).any {
            it.value.lowercase() !in setOf("в", "во", "на", "по", "для", "из", "россии", "россия")
        }
        // Keep short place-based service requests, and accept explicit contact requests for
        // arbitrary named organizations (banks, schools, shops, agencies, clinics, etc.).
        return (hasPlace && (service || explicit)) || (service && explicit) ||
            (explicit && hasOrganizationTarget)
    }

    fun contactSearchSubject(prompt: String): String {
        var subject = prompt.trim()
        val commandPrefixes = listOf(
            "найди в интернете", "найдите в интернете", "поищи в интернете", "поищите в интернете",
            "найди в сети", "найдите в сети", "найди мне", "найдите мне",
            "поищи", "поищите", "найди", "найдите", "подскажи", "подскажите",
            "покажи", "покажите", "мне нужен", "мне нужна", "мне нужно", "нужен", "нужна", "нужно"
        )
        val prefix = commandPrefixes.firstOrNull { subject.startsWith(it, ignoreCase = true) }
        if (prefix != null) subject = subject.substring(prefix.length).trim()
        subject = subject.replace(
            Regex("""(?iu)(?<![\p{L}])(?:номер\s+телефона|телефон|контактные\s+данные|контакты|адрес|график\s+работы|часы\s+работы|в\s+интернете|в\s+сети|пожалуйста|мне|мой|моя|моё|свой|своя|своё|как|узнать|найти|посмотреть)(?![\p{L}])"""),
            " "
        )
        return subject.replace(Regex("""[\s,.;:!?—-]+"""), " ").trim()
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
        OfficialSite("ozon.ru", "Ozon", Regex("""(?iu)(?<![\p{L}])(?:озон\p{L}*|ozon)(?![\p{L}])""")),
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
        var target = prompt.trim()
        val normalized = target.lowercase().replace("ё", "е")
        val prefixes = listOf(
            "найди мне официальную ссылку на", "найдите мне официальную ссылку на",
            "найди официальную ссылку на", "найдите официальную ссылку на",
            "найди мне ссылку на", "найдите мне ссылку на",
            "найди ссылку на", "найдите ссылку на",
            "поищи ссылку на", "поищите ссылку на",
            "дай мне ссылку на", "дайте мне ссылку на",
            "дай ссылку на", "дайте ссылку на",
            "покажи ссылку на", "покажите ссылку на",
            "пришли ссылку на", "пришлите ссылку на",
            "найди официальную ссылку", "найди ссылку",
            "найдите официальную ссылку", "найдите ссылку",
            "дай официальную ссылку", "дай ссылку",
            "дайте официальную ссылку", "дайте ссылку",
            "покажи официальную ссылку", "покажи ссылку",
            "покажите официальную ссылку", "покажите ссылку",
            "официальную ссылку на", "официальную ссылку",
            "ссылку на", "ссылку"
        )
        val prefix = prefixes.firstOrNull { normalized.startsWith(it) }
        if (prefix != null) target = target.substring(prefix.length).trim()
        target = target.trimEnd('.', ',', '!', '?', ';', ':')
        if (target.isBlank()) return ""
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
