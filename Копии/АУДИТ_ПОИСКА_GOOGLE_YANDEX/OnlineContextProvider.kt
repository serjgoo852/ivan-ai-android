package com.ivan.ai.llm

import android.net.Uri
import android.text.Html
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Supplies the local model with device time and optional fresh web context.
 * Uses ordinary HTTPS and the existing INTERNET permission; no GMS dependency.
 */
object OnlineContextProvider {
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 8_000
    private const val MAX_RESPONSE_BYTES = 420_000
    private const val MAX_RESULTS = 3
    private const val MAX_CONTEXT_CHARS = 1_700

    private data class SearchItem(val title: String, val snippet: String, val url: String)

    fun enrichPrompt(userPrompt: String, onlineSearchEnabled: Boolean): String {
        val timeContext = buildDeviceTimeContext()
        val onlineContext = when {
            !onlineSearchEnabled ->
                "Онлайн-поиск выключен пользователем. Не утверждай, что проверял свежие данные; " +
                    "обозначь, если для ответа нужны актуальные сведения из сети."
            !requiresFreshData(userPrompt) ->
                "Онлайн-поиск включён, но для этого запроса не запускался: запрос не требует свежих сетевых данных."
            else -> searchContext(userPrompt)
        }

        return buildString {
            appendLine("[ДОВЕРЕННЫЙ КОНТЕКСТ УСТРОЙСТВА]")
            appendLine(timeContext)
            appendLine()
            appendLine("[ОНЛАЙН-КОНТЕКСТ]")
            appendLine(onlineContext.take(MAX_CONTEXT_CHARS))
            appendLine()
            appendLine("[ЗАПРОС ПОЛЬЗОВАТЕЛЯ]")
            append(userPrompt)
        }
    }

    private fun buildDeviceTimeContext(): String = runCatching {
        val now = ZonedDateTime.now()
        val date = now.format(
            DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.forLanguageTag("ru-RU"))
        )
        val time = now.format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT))
        "Системные дата и время устройства: $date, $time. " +
            "Часовой пояс: ${now.zone.id}; смещение UTC: ${now.offset.id}. " +
            "Это локальное системное время устройства; используй его для вопросов о текущей дате и времени."
    }.getOrElse {
        "Не удалось получить системные дату, время и часовой пояс устройства. Не угадывай их."
    }

    private fun requiresFreshData(prompt: String): Boolean {
        val text = prompt.lowercase(Locale.ROOT)
        val timeOnlyTerms = listOf(
            "который час", "сколько времени", "текущее время",
            "какая сегодня дата", "what time is it", "current time"
        )
        val liveSubjectTerms = listOf(
            "погод", "температур", "прогноз", "новост", "курс валют", "курс доллара",
            "курс евро", "обменный курс", "котиров", "акци", "биткоин", "криптовалют",
            "latest", "weather", "forecast", "news", "exchange rate", "stock price"
        )
        if (timeOnlyTerms.any(text::contains) && liveSubjectTerms.none(text::contains)) return false
        val freshnessTerms = listOf(
            "сегодня", "сейчас", "на данный момент", "последние", "свеж",
            "актуальн", "обновлен", "за этот год", "в этом году", "вчера",
            "на этой неделе", "найди в интернете", "поищи в интернете",
            "проверь в сети", "источники", "ссылки на", "current", "right now",
            "today", "search the web"
        )
        return liveSubjectTerms.any(text::contains) || freshnessTerms.any(text::contains)
    }

    private fun searchContext(prompt: String): String {
        val query = prompt.trim().replace(Regex("""\s+"""), " ").take(280)
        if (query.isBlank()) return "Поиск не выполнен: пустой запрос."
        return try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val connection = URL("https://html.duckduckgo.com/html/?q=$encoded")
                .openConnection() as HttpURLConnection
            connection.apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"
                )
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
                setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.7")
            }
            try {
                val status = connection.responseCode
                if (status !in 200..299) {
                    return "Онлайн-поиск не выполнен: сервер поиска вернул HTTP $status. Не делай выводов о свежих данных."
                }
                val html = connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0 || total >= MAX_RESPONSE_BYTES) break
                        val allowed = minOf(count, MAX_RESPONSE_BYTES - total)
                        output.write(buffer, 0, allowed)
                        total += allowed
                    }
                    output.toString("UTF-8")
                }
                val items = parseResults(html)
                if (items.isEmpty()) {
                    "Поисковый сервер ответил, но краткие результаты извлечь не удалось. " +
                        "Не утверждай, что свежие сведения подтверждены; предложи повторить запрос позже."
                } else {
                    buildString {
                        appendLine("Поиск выполнен. Ниже краткие сниппеты, а не полные статьи; учитывай даты и проверяй согласованность.")
                        items.take(MAX_RESULTS).forEachIndexed { index, item ->
                            appendLine("${index + 1}. ${item.title}")
                            if (item.snippet.isNotBlank()) appendLine(item.snippet)
                            appendLine("Источник: ${item.url}")
                        }
                        append("Если сниппеты не подтверждают ответ, сообщи об ограничении. Не придумывай детали и не представляй сниппет как полный материал.")
                    }.take(MAX_CONTEXT_CHARS)
                }
            } finally {
                connection.disconnect()
            }
        } catch (_: Exception) {
            "Онлайн-поиск недоступен: нет соединения, произошёл тайм-аут или сервер не ответил. " +
                "Не заявляй, что информация проверена; обозначь отсутствие актуальных данных."
        }
    }

    private fun parseResults(html: String): List<SearchItem> {
        val anchors = Regex(
            """(?is)<a\b(?=[^>]*class=["'][^"']*result__a[^"']*["'])([^>]*)>(.*?)</a>"""
        ).findAll(html).toList()
        val snippets = Regex(
            """(?is)<(?:a|div)\b[^>]*class=["'][^"']*result__snippet[^"']*["'][^>]*>(.*?)</(?:a|div)>"""
        ).findAll(html).map { cleanHtml(it.groupValues[1]).take(220) }.toList()

        return anchors.take(MAX_RESULTS).mapIndexedNotNull { index, match ->
            val attrs = match.groupValues[1]
            val rawUrl = Regex("""(?is)href=["']([^"']+)["']""")
                .find(attrs)?.groupValues?.get(1) ?: return@mapIndexedNotNull null
            val url = decodeResultUrl(rawUrl)
            if (!url.startsWith("http://") && !url.startsWith("https://")) return@mapIndexedNotNull null
            val title = cleanHtml(match.groupValues[2]).take(120)
            if (title.isBlank()) return@mapIndexedNotNull null
            SearchItem(title, snippets.getOrNull(index).orEmpty(), url.take(180))
        }.distinctBy { it.url }
    }

    private fun decodeResultUrl(raw: String): String {
        val normalized = raw.replace("&amp;", "&")
        return Uri.parse(normalized).getQueryParameter("uddg") ?: normalized
    }

    private fun cleanHtml(raw: String): String =
        Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
            .replace(Regex("""\s+"""), " ")
            .trim()
}
