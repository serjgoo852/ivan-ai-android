package com.ivan.ai.llm

import android.net.Uri
import android.text.Html
import android.util.Xml
import org.json.JSONException
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.StringReader
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

/**
 * Supplies the local model with device time and optional fresh web context.
 * Uses ordinary HTTPS and public no-key data APIs; no GMS dependency.
 */
object OnlineContextProvider {
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MAX_RESPONSE_BYTES = 420_000
    private const val MAX_RESULTS = 3
    private const val MAX_CONTEXT_CHARS = 1_700
    private const val USER_AGENT = "IvanAI-Android/1.0 (Android)"

    private data class SearchItem(val title: String, val snippet: String, val url: String)
    private data class DivFrame(val start: Int, val isResultCard: Boolean)
    private data class CurrencyPair(val base: String, val quote: String)
    private class HttpStatusException(val status: Int) : IOException("HTTP $status")

    @Volatile private var activeConnection: HttpURLConnection? = null
    private val networkCancellationEpoch = AtomicLong(0)

    private val timeOnlyPatterns = listOf(
        Regex("""(?iu)(?<![\p{L}])который\s+час(?![\p{L}])"""),
        Regex("""(?iu)(?<![\p{L}])сколько\s+времени(?![\p{L}])"""),
        Regex("""(?iu)(?<![\p{L}])текущее\s+время(?![\p{L}])"""),
        Regex("""(?iu)(?<![\p{L}])какая\s+сегодня\s+дата(?![\p{L}])"""),
        Regex("""(?iu)(?<![\p{L}])what\s+time\s+is\s+it(?![\p{L}])"""),
        Regex("""(?iu)(?<![\p{L}])current\s+time(?![\p{L}])""")
    )
    private val explicitSearchPattern = Regex(
        """(?iu)(?<![\p{L}])(?:найди(?:те)?|поищи(?:те)?|загугли(?:те)?|проверь(?:те)?|посмотри(?:те)?|узнай(?:те)?|ищи|найти|поискать|search|google)(?![\p{L}])"""
    )
    private val weatherPattern = Regex(
        """(?iu)(?<![\p{L}])(?:погод\p{L}*|температур\p{L}*|прогноз\p{L}*)(?![\p{L}])"""
    )
    private val currencyPattern = Regex(
        """(?iu)(?<![\p{L}])(?:валют\p{L}*|доллар\p{L}*|евро|рубл\p{L}*|фунт\p{L}*|юан\p{L}*|курс(?:а|у|ом|е|ы|ов)?)(?![\p{L}])"""
    )
    private val pricePattern = Regex(
        """(?iu)(?<![\p{L}])(?:сколько\s+(?:сейчас\s+)?стоит|поч[её]м|стоимост\p{L}*|цен[ауыые]\s+на)(?![\p{L}])"""
    )
    private val currentFactPattern = Regex(
        """(?iu)(?<![\p{L}])(?:кто\s+сейчас|кто\s+возглавляет|расписани\p{L}*|сч[её]т\s+матча|результат\s+(?:матча|игры)|победител\p{L}*)(?![\p{L}])"""
    )
    private val newsPattern = Regex("""(?iu)(?<![\p{L}])новост\p{L}*(?![\p{L}])""")
    private val marketPattern = Regex(
        """(?iu)(?<![\p{L}])(?:котиров\p{L}*|акци\p{L}*|биткоин\p{L}*|криптовалют\p{L}*|stock\s+price|exchange\s+rate|weather|forecast|latest|news)(?![\p{L}])"""
    )
    private val freshnessPattern = Regex(
        """(?iu)(?<![\p{L}])(?:сегодня|сейчас|на\s+данный\s+момент|последни\p{L}*|актуальн\p{L}*|обновл[её]нн\p{L}*|за\s+этот\s+год|в\s+этом\s+году|вчера|на\s+этой\s+неделе|right\s+now|today|current)(?![\p{L}])"""
    )

    fun enrichPrompt(
        userPrompt: String,
        onlineSearchEnabled: Boolean,
        shouldCancel: () -> Boolean = { false }
    ): String {
        val requestNetworkEpoch = networkCancellationEpoch.get()
        val isCancelled = { shouldCancel() || networkCancellationEpoch.get() != requestNetworkEpoch }
        val timeContext = buildDeviceTimeContext()
        val onlineContext = when {
            !onlineSearchEnabled ->
                "Онлайн-поиск выключен пользователем. Не утверждай, что проверял свежие данные; " +
                    "обозначь, если для ответа нужны актуальные сведения из сети."
            isCancelled() -> "Сетевой запрос отменён пользователем."
            !requiresFreshData(userPrompt) ->
                "Онлайн-поиск включён, но для этого запроса не запускался: запрос не требует свежих сетевых данных."
            else -> fetchRelevantContext(userPrompt, isCancelled)
        }
        val finalOnlineContext = if (isCancelled() && onlineSearchEnabled && requiresFreshData(userPrompt)) {
            "Сетевой запрос отменён пользователем или выключен переключателем. Свежие данные не получены."
        } else onlineContext

        return buildString {
            appendLine("[ДОВЕРЕННЫЙ КОНТЕКСТ УСТРОЙСТВА]")
            appendLine(timeContext)
            appendLine()
            appendLine("[ОНЛАЙН-КОНТЕКСТ]")
            appendLine(finalOnlineContext.take(MAX_CONTEXT_CHARS))
            appendLine()
            appendLine("[ЗАПРОС ПОЛЬЗОВАТЕЛЯ]")
            append(userPrompt)
        }
    }

    /** Disconnect the active HTTP request when the owner presses Stop. */
    fun cancelActiveRequest() {
        networkCancellationEpoch.incrementAndGet()
        activeConnection?.disconnect()
    }

    private fun buildDeviceTimeContext(): String = runCatching {
        val now = ZonedDateTime.now()
        val date = now.format(
            DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.forLanguageTag("ru-RU"))
        )
        val time = now.format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT))
        "Системные дата и время устройства: $date, $time. " +
            "Часовой пояс: ${now.zone.id}; смещение UTC: ${now.offset.id}. Это локальное системное время устройства."
    }.getOrElse {
        "Не удалось получить системные дату, время и часовой пояс устройства. Не угадывай их."
    }

    private fun requiresFreshData(prompt: String): Boolean {
        val text = prompt.trim()
        if (text.isEmpty()) return false
        val hasLiveSubject = weatherPattern.containsMatchIn(text) ||
            newsPattern.containsMatchIn(text) ||
            marketPattern.containsMatchIn(text) ||
            currentFactPattern.containsMatchIn(text) ||
            isCurrencyRequest(text)
        val isTimeOnly = timeOnlyPatterns.any { it.containsMatchIn(text) }
        if (isTimeOnly && !hasLiveSubject && !explicitSearchPattern.containsMatchIn(text)) return false
        return hasLiveSubject ||
            explicitSearchPattern.containsMatchIn(text) ||
            pricePattern.containsMatchIn(text) ||
            freshnessPattern.containsMatchIn(text)
    }

    private fun fetchRelevantContext(prompt: String, shouldCancel: () -> Boolean): String {
        if (shouldCancel()) throw CancellationException("Запрос отменён.")
        return try {
            when {
                weatherPattern.containsMatchIn(prompt) -> weatherContext(prompt, shouldCancel)
                isCurrencyRequest(prompt) -> currencyContext(prompt, shouldCancel)
                else -> searchContext(prompt, shouldCancel)
            }
        } catch (_: CancellationException) {
            "Сетевой запрос отменён пользователем. Не продолжай его и не утверждай, что данные получены."
        } catch (error: Exception) {
            "Не удалось получить актуальные данные: ${describeNetworkError(error)}. " +
                "Не утверждай, что информация проверена; сообщи об отсутствии свежих данных."
        }
    }

    private fun isCurrencyRequest(prompt: String): Boolean =
        currencyPattern.containsMatchIn(prompt) &&
            (pricePattern.containsMatchIn(prompt) ||
                Regex("""(?iu)(?<![\p{L}])курс(?:а|у|ом|е|ы|ов)?(?![\p{L}])""").containsMatchIn(prompt) ||
                Regex("""(?iu)(?<![\p{L}])к\s+(?:рубл\p{L}*|доллар\p{L}*|евро|фунт\p{L}*|юан\p{L}*)(?![\p{L}])""").containsMatchIn(prompt))

    private fun searchContext(prompt: String, shouldCancel: () -> Boolean): String {
        val query = buildSearchQuery(prompt).take(280)
        if (query.isBlank()) return "Поиск не выполнен: пустой запрос."
        val encoded = URLEncoder.encode(query, "UTF-8")
        val html = requestText(
            "https://html.duckduckgo.com/html/?q=$encoded",
            "text/html,application/xhtml+xml",
            shouldCancel
        )
        if (isAntiBotPage(html)) {
            return "Поисковый сервер вернул защитную страницу (captcha/anti-bot), а не результаты. Актуальные сведения не подтверждены."
        }
        val items = try {
            parseResults(html)
        } catch (error: Exception) {
            throw IllegalStateException("Ошибка разбора HTML выдачи: ${error.message ?: error.javaClass.simpleName}", error)
        }
        if (items.isEmpty()) {
            return "Сервер поиска ответил, но результаты не найдены или формат выдачи изменился. Актуальные сведения не подтверждены."
        }
        return buildString {
            appendLine("Поиск выполнен. Ниже краткие выдержки из выдачи, не полные статьи.")
            items.take(MAX_RESULTS).forEachIndexed { index, item ->
                appendLine("${index + 1}. ${item.title}")
                if (item.snippet.isNotBlank()) appendLine(item.snippet)
                appendLine("Источник: ${item.url}")
            }
            append("Используй только подтверждённые выдержками сведения; не придумывай детали.")
        }.take(MAX_CONTEXT_CHARS)
    }

    private fun buildSearchQuery(prompt: String): String {
        var query = prompt.trim().replace(Regex("""\s+"""), " ")
        val prefixes = listOf(
            "найди информацию про", "найди информацию о", "найди сведения о",
            "поищи информацию про", "поищи информацию о", "поищи в интернете",
            "найди в интернете", "загугли", "проверь в интернете", "проверь в сети",
            "найди", "поищи", "посмотри", "узнай", "search for", "search the web"
        )
        for (prefix in prefixes) {
            if (query.startsWith(prefix, ignoreCase = true)) {
                query = query.substring(prefix.length).trim()
                break
            }
        }
        return query.ifBlank { prompt.trim() }
    }

    private fun weatherContext(prompt: String, shouldCancel: () -> Boolean): String {
        val requestedPlace = extractWeatherLocation(prompt)
            ?: return "Для точного прогноза погоды укажи город. Геолокация телефона приложением не запрашивается."
        val location = geocode(requestedPlace, shouldCancel)
            ?: vladimirAlexandrovskoyeFallback(requestedPlace)
            ?: return "Не удалось определить населённый пункт «$requestedPlace». Укажи регион/район или ближайший крупный город; прогноз другого места подставлять не буду."
        val url = "https://api.open-meteo.com/v1/forecast?" +
            "latitude=${location.optDouble("latitude")}&longitude=${location.optDouble("longitude")}" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,weather_code,wind_speed_10m" +
            "&timezone=auto&forecast_days=1"
        val json = JSONObject(requestText(url, "application/json", shouldCancel))
        val current = json.optJSONObject("current")
            ?: throw JSONException("В ответе погоды отсутствует объект current.")
        val temperature = current.requiredNumber("temperature_2m")
        val feelsLike = current.requiredNumber("apparent_temperature")
        val humidity = current.requiredNumber("relative_humidity_2m")
        val precipitation = current.requiredNumber("precipitation")
        val wind = current.requiredNumber("wind_speed_10m")
        val weatherCode = current.optInt("weather_code", -1)
        val time = current.optString("time", "не указано")
        val city = location.optString("name", requestedPlace)
        val district = location.optString("admin2", "")
        val region = location.optString("admin1", "")
        val country = location.optString("country", "")
        val timezone = json.optString("timezone", "")
        val placeLabel = listOf(city, district, region, country)
            .filter { it.isNotBlank() }.distinct().joinToString(", ")
        return "ПРЯМЫЕ ДАННЫЕ ПОГОДЫ (Open-Meteo): $placeLabel. " +
            "На $time${if (timezone.isNotBlank()) " ($timezone)" else ""}: " +
            "${formatNumber(temperature)} °C, ощущается как ${formatNumber(feelsLike)} °C; " +
            "${weatherDescription(weatherCode)}; влажность ${formatNumber(humidity)}%; " +
            "ветер ${formatNumber(wind)} км/ч; осадки ${formatNumber(precipitation)} мм. " +
            "Источник: https://open-meteo.com/."
    }

    private fun geocode(place: String, shouldCancel: () -> Boolean): JSONObject? {
        val expectedVillage = isVladimirAlexandrovskoye(place)
        for (candidate in locationCandidates(place)) {
            if (shouldCancel()) throw CancellationException("Запрос отменён.")
            val encoded = URLEncoder.encode(candidate, "UTF-8")
            val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=10&language=ru&format=json"
            val json = JSONObject(requestText(url, "application/json", shouldCancel))
            val results = json.optJSONArray("results") ?: continue
            if (results.length() == 0) continue

            val matches = (0 until results.length()).map { results.getJSONObject(it) }
            val russianMatches = matches.filter {
                it.optString("country_code").equals("RU", ignoreCase = true)
            }
            val candidates = russianMatches.ifEmpty { matches }
            if (expectedVillage) {
                val exactVillage = candidates.filter {
                    normalizeSettlementName(it.optString("name")) == "владимироалександровское"
                }
                if (exactVillage.isNotEmpty()) {
                    return exactVillage.maxByOrNull { it.optInt("population", 0) }
                }
                continue
            }
            return candidates.maxByOrNull { it.optInt("population", 0) }
        }
        return null
    }

    /**
     * Open-Meteo can omit this small settlement from name search. The explicit,
     * user-supplied village coordinates are used only for this exact normalized alias.
     */
    private fun vladimirAlexandrovskoyeFallback(place: String): JSONObject? {
        if (!isVladimirAlexandrovskoye(place)) return null
        return JSONObject()
            .put("name", "Владимиро-Александровское")
            .put("latitude", 42.89)
            .put("longitude", 133.08)
            .put("country", "Россия")
            .put("country_code", "RU")
            .put("admin1", "Приморский край")
            .put("admin2", "Партизанский район")
    }

    private fun isVladimirAlexandrovskoye(place: String): Boolean =
        normalizeSettlementName(place) in setOf(
            "владимироалександровское",
            "владимиралександровское",
            "владимироалександровском",
            "владимиралександровском",
            "владимироалександровского",
            "владимиралександровского",
            "владимироалександровскому",
            "владимиралександровскому",
            "владимироалександровским",
            "владимиралександровским"
        )

    private fun normalizeSettlementName(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .replace(Regex("""[^а-яa-z]"""), "")


    private fun extractWeatherLocation(prompt: String): String? {
        val patterns = listOf(
            // "Какая погода в Находке", "погоду во Владивостоке".
            Regex("""(?iu)(?:погод\p{L}*|температур\p{L}*|прогноз\p{L}*).*?\b(?:в|во|для)\s+(?:(?:городе|селе|посёлке|поселке|деревне)\s+)?([А-ЯЁA-Z][А-ЯЁа-яёA-Za-z-]*(?:\s+[А-ЯЁа-яёA-Za-z-]+){0,3})"""),
            // "Владимиро-Александровское, найди мне погоду" / "село Владимиро-Александровское, найди погоду".
            Regex("""(?iu)^\s*(?:(?:город|село|посёлок|поселок|деревня)\s+)?([А-ЯЁ][А-ЯЁа-яёA-Za-z-]*(?:\s+[А-ЯЁа-яёA-Za-z-]+){0,3})\s*[,—]\s*(?:(?:найди|поищи|узнай|посмотри)\s+)?(?:мне\s+)?(?:какую\s+)?погод\p{L}*"""),
            // "Владимиро-Александровское — найди погоду".
            Regex("""(?iu)^\s*(?:(?:город|село|посёлок|поселок|деревня)\s+)?([А-ЯЁ][А-ЯЁа-яёA-Za-z-]*(?:\s+[А-ЯЁа-яёA-Za-z-]+){0,3})\s+(?:найди|поищи|узнай|посмотри)\b.*?погод\p{L}*"""),
            // "Во Владимиро-Александровском какая погода?".
            Regex("""(?iu)^\s*(?:в|во|для)\s+(?:(?:городе|селе|посёлке|поселке|деревне)\s+)?([А-ЯЁ][А-ЯЁа-яёA-Za-z-]*(?:\s+[А-ЯЁа-яёA-Za-z-]+){0,2}?)\s*[,—]?\s*(?:какая|какой|какое|что|найди|поищи|узнай|посмотри)\b.*?погод\p{L}*""")
        )
        val raw = patterns.firstNotNullOfOrNull { it.find(prompt)?.groupValues?.get(1) } ?: return null
        val cleaned = raw.trim()
            .replace(Regex("""(?iu)\s+(?:на\s+сегодня|сегодня|завтра|сейчас|на\s+выходных|на\s+неделе|почасовой)\b.*$"""), "")
            .trim().trim(',', '.', '!', '?', ';', '—')
        return cleaned.takeIf { it.length in 2..60 }
    }

    /**
     * Open-Meteo expects the place name, not its Russian locative/instrumental form.
     * Try the original text first, then common inflection reversals. These are search
     * candidates only; the geocoder's returned canonical name remains authoritative.
     */
    private fun locationCandidates(place: String): List<String> {
        val normalized = place.trim().replace('ё', 'е').replace('Ё', 'Е')
        if (isVladimirAlexandrovskoye(normalized)) {
            return listOf(
                "Владимиро-Александровское",
                "Владимиро Александровское",
                "Владимир Александровское"
            )
        }
        val candidates = linkedSetOf(normalized)
        when {
            normalized.endsWith("ском", ignoreCase = true) ->
                candidates += normalized.dropLast(4) + "ское"
            normalized.endsWith("цком", ignoreCase = true) ->
                candidates += normalized.dropLast(4) + "цкое"
            normalized.endsWith("оке", ignoreCase = true) ->
                candidates += normalized.dropLast(1)
            normalized.endsWith("ске", ignoreCase = true) ->
                candidates += normalized.dropLast(1)
            normalized.endsWith("ке", ignoreCase = true) ->
                candidates += normalized.dropLast(2) + "ка"
            normalized.endsWith("ге", ignoreCase = true) ->
                candidates += normalized.dropLast(2) + "га"
            normalized.endsWith("де", ignoreCase = true) ->
                candidates += normalized.dropLast(2) + "да"
            normalized.endsWith("те", ignoreCase = true) ->
                candidates += normalized.dropLast(2) + "та"
            normalized.endsWith("не", ignoreCase = true) ->
                candidates += normalized.dropLast(2) + "на"
            normalized.endsWith("ле", ignoreCase = true) ->
                candidates += normalized.dropLast(2) + "ла"
            normalized.endsWith("ве", ignoreCase = true) ->
                candidates += normalized.dropLast(2) + "ва"
            normalized.endsWith("ре", ignoreCase = true) ->
                candidates += normalized.dropLast(2) + "ра"
            normalized.endsWith("це", ignoreCase = true) ->
                candidates += normalized.dropLast(2) + "ца"
            normalized.endsWith("и", ignoreCase = true) ->
                candidates += normalized.dropLast(1) + "ь"
        }
        return candidates.filter { it.isNotBlank() }
    }

    private fun currencyContext(prompt: String, shouldCancel: () -> Boolean): String {
        val pair = currencyPair(prompt)
            ?: return "Не удалось определить валютную пару. Уточни, например: «курс доллара к рублю»."
        val url = "https://api.frankfurter.dev/v2/rate/${pair.base}/${pair.quote}"
        try {
            val json = JSONObject(requestText(url, "application/json", shouldCancel))
            val date = json.optString("date", "дата не указана")
            val rate = json.optDouble("rate", Double.NaN)
            if (!rate.isFinite() || rate <= 0.0) {
                throw JSONException("В ответе Frankfurter отсутствует корректный курс.")
            }
            return formatCurrencyContext(pair, rate, date, "Frankfurter",
                "Это справочный среднерыночный курс, не курс покупки/продажи банка или обменника.",
                "https://frankfurter.dev/")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (primaryError: Exception) {
            val cbrCurrency = when {
                pair.quote == "RUB" && pair.base in setOf("USD", "EUR") -> pair.base
                pair.base == "RUB" && pair.quote in setOf("USD", "EUR") -> pair.quote
                else -> null
            } ?: throw primaryError

            try {
                val xml = requestText(
                    "https://www.cbr.ru/scripts/XML_daily.asp",
                    "application/xml,text/xml",
                    shouldCancel
                )
                val cbrPerUnit = parseCbrRatePerUnit(xml, cbrCurrency)
                    ?: throw JSONException("ЦБ РФ не вернул курс $cbrCurrency.")
                val fallbackRate = if (pair.quote == "RUB") cbrPerUnit else 1.0 / cbrPerUnit
                val date = Regex("""(?is)<ValCurs\b[^>]*\bDate=["']([^"']+)["']""")
                    .find(xml)?.groupValues?.get(1) ?: "дата не указана"
                return formatCurrencyContext(
                    pair, fallbackRate, date, "ЦБ РФ",
                    "Официальный курс Банка России; это не курс покупки/продажи банка или обменника.",
                    "https://www.cbr.ru/"
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (fallbackError: Exception) {
                throw IllegalStateException(
                    "Не удалось получить курс из Frankfurter (${describeNetworkError(primaryError)}) " +
                        "и резервного источника ЦБ РФ (${describeNetworkError(fallbackError)})."
                )
            }
        }
    }

    private fun formatCurrencyContext(
        pair: CurrencyPair,
        rate: Double,
        date: String,
        provider: String,
        note: String,
        source: String
    ): String {
        if (!rate.isFinite() || rate <= 0.0) throw JSONException("Источник вернул некорректный курс.")
        val formatted = BigDecimal(rate.toString()).setScale(4, RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString()
        return "ПРЯМОЙ СПРАВОЧНЫЙ КУРС ($provider): на $date 1 ${pair.base} = $formatted ${pair.quote}. " +
            "$note Источник: $source."
    }

    private fun parseCbrRatePerUnit(xml: String, currencyCode: String): Double? {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "Valute") {
                var code = ""
                var nominal = 1.0
                var value = Double.NaN
                var inner = parser.next()
                while (!(inner == XmlPullParser.END_TAG && parser.name == "Valute") &&
                    inner != XmlPullParser.END_DOCUMENT
                ) {
                    if (inner == XmlPullParser.START_TAG) {
                        when (parser.name) {
                            "CharCode" -> code = parser.nextText().trim()
                            "Nominal" -> nominal = parser.nextText().trim().toDoubleOrNull() ?: 1.0
                            "Value" -> value = parser.nextText().trim()
                                .replace(" ", "").replace(',', '.').toDoubleOrNull() ?: Double.NaN
                        }
                    }
                    inner = parser.next()
                }
                if (code.equals(currencyCode, ignoreCase = true) &&
                    nominal.isFinite() && nominal > 0.0 && value.isFinite() && value > 0.0
                ) {
                    return value / nominal
                }
            }
            event = parser.next()
        }
        return null
    }

    private fun currencyPair(prompt: String): CurrencyPair? {
        val text = prompt.lowercase(Locale.ROOT)
        val base = when {
            Regex("""(?iu)(?<![\p{L}])доллар\p{L}*""").containsMatchIn(text) -> "USD"
            Regex("""(?iu)(?<![\p{L}])евро(?![\p{L}])""").containsMatchIn(text) -> "EUR"
            Regex("""(?iu)(?<![\p{L}])фунт\p{L}*""").containsMatchIn(text) -> "GBP"
            Regex("""(?iu)(?<![\p{L}])юан\p{L}*""").containsMatchIn(text) -> "CNY"
            Regex("""(?iu)(?<![\p{L}])рубл\p{L}*""").containsMatchIn(text) -> "RUB"
            else -> return null
        }
        val quote = when {
            Regex("""(?iu)\bк\s+(?:российск\p{L}*\s+)?рубл\p{L}*|\bв\s+рубл\p{L}*""").containsMatchIn(text) -> "RUB"
            Regex("""(?iu)\bк\s+доллар\p{L}*|\bв\s+доллар\p{L}*""").containsMatchIn(text) -> "USD"
            Regex("""(?iu)\bк\s+евро|\bв\s+евро""").containsMatchIn(text) -> "EUR"
            Regex("""(?iu)\bк\s+фунт\p{L}*|\bв\s+фунт\p{L}*""").containsMatchIn(text) -> "GBP"
            Regex("""(?iu)\bк\s+юан\p{L}*|\bв\s+юан\p{L}*""").containsMatchIn(text) -> "CNY"
            base == "RUB" -> "USD"
            else -> "RUB"
        }
        if (base == quote) return null
        return CurrencyPair(base, quote)
    }

    private fun requestText(url: String, accept: String, shouldCancel: () -> Boolean): String {
        if (shouldCancel()) throw CancellationException("Запрос отменён.")
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", accept)
            setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.7")
        }
        activeConnection = connection
        try {
            if (shouldCancel()) throw CancellationException("Запрос отменён.")
            val status = connection.responseCode
            if (status !in 200..299) throw HttpStatusException(status)
            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    if (shouldCancel()) throw CancellationException("Запрос отменён.")
                    val count = input.read(buffer)
                    if (count < 0 || total >= MAX_RESPONSE_BYTES) break
                    val allowed = minOf(count, MAX_RESPONSE_BYTES - total)
                    output.write(buffer, 0, allowed)
                    total += allowed
                }
                output.toByteArray()
            }
            if (shouldCancel()) throw CancellationException("Запрос отменён.")
            return String(bytes, Charsets.UTF_8)
        } finally {
            connection.disconnect()
            if (activeConnection === connection) activeConnection = null
        }
    }

    private fun parseResults(html: String): List<SearchItem> {
        if (isAntiBotPage(html)) return emptyList()
        val results = mutableListOf<SearchItem>()
        for (card in extractResultCards(html)) {
            val anchor = Regex(
                """(?is)<a\b(?=[^>]*class=["'][^"']*\bresult__a\b[^"']*["'])([^>]*)>(.*?)</a\s*>"""
            ).find(card) ?: continue
            val rawUrl = Regex("""(?is)\bhref=["']([^"']+)["']""")
                .find(anchor.groupValues[1])?.groupValues?.get(1) ?: continue
            val url = decodeResultUrl(rawUrl) ?: continue
            val title = cleanHtml(anchor.groupValues[2]).take(140)
            if (title.isBlank()) continue
            val snippetMatch = Regex(
                """(?is)<(a|div|span)\b(?=[^>]*class=["'][^"']*\bresult__snippet\b[^"']*["'])[^>]*>(.*?)</\1\s*>"""
            ).find(card)
            val snippet = snippetMatch?.groupValues?.get(2)?.let(::cleanHtml)?.take(260).orEmpty()
            results += SearchItem(title, snippet, url.take(220))
        }
        return results.distinctBy { it.url }.take(MAX_RESULTS)
    }

    /** Extract each outer DDG .result div; nested divs stay within their own card. */
    private fun extractResultCards(html: String): List<String> {
        val tagPattern = Regex("""(?is)</?div\b[^>]*>""")
        val stack = mutableListOf<DivFrame>()
        val cards = mutableListOf<String>()
        for (match in tagPattern.findAll(html)) {
            val tag = match.value
            if (tag.startsWith("</", ignoreCase = true)) {
                if (stack.isNotEmpty()) {
                    val frame = stack.removeAt(stack.lastIndex)
                    if (frame.isResultCard && stack.none { it.isResultCard }) {
                        cards += html.substring(frame.start, match.range.last + 1)
                    }
                }
            } else if (!tag.endsWith("/>")) {
                val classValue = Regex("""(?is)\bclass=["']([^"']+)["']""")
                    .find(tag)?.groupValues?.get(1).orEmpty()
                val classes = classValue.split(Regex("""\s+"""))
                stack += DivFrame(
                    match.range.first,
                    classes.any { it == "result" || it.startsWith("result--") }
                )
            }
        }
        return cards
    }

    private fun decodeResultUrl(raw: String): String? {
        val normalized = raw.replace("&amp;", "&")
        val parsed = Uri.parse(normalized)
        val candidate = parsed.getQueryParameter("uddg") ?: normalized
        val uri = Uri.parse(candidate)
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        return candidate.takeIf {
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        }
    }

    private fun isAntiBotPage(html: String): Boolean {
        val lower = html.lowercase(Locale.ROOT)
        return listOf(
            "anomaly-modal", "captcha", "challenge-form", "verify you are human",
            "unfortunately, bots use duckduckgo", "automated requests", "security challenge"
        ).any(lower::contains)
    }

    private fun JSONObject.requiredNumber(name: String): Double {
        val value = optDouble(name, Double.NaN)
        if (!value.isFinite()) throw JSONException("Отсутствует числовое поле $name.")
        return value
    }

    private fun formatNumber(value: Double): String =
        BigDecimal(value.toString()).setScale(1, RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString().replace('.', ',')

    private fun weatherDescription(code: Int): String = when (code) {
        0 -> "ясно"
        1 -> "преимущественно ясно"
        2 -> "переменная облачность"
        3 -> "пасмурно"
        45, 48 -> "туман"
        51, 53, 55 -> "морось"
        56, 57 -> "ледяная морось"
        61, 63, 65 -> "дождь"
        66, 67 -> "ледяной дождь"
        71, 73, 75, 77 -> "снег"
        80, 81, 82 -> "ливневый дождь"
        85, 86 -> "снегопад"
        95, 96, 99 -> "гроза"
        else -> "погодные условия не определены"
    }

    private fun describeNetworkError(error: Throwable): String = when (error) {
        is CancellationException -> "запрос отменён"
        is SocketTimeoutException -> "тайм-аут соединения или чтения"
        is UnknownHostException -> "DNS не смог определить адрес сервера (проверь интернет/DNS)"
        is SSLHandshakeException -> "ошибка SSL/TLS при установлении защищённого соединения"
        is SSLException -> "ошибка SSL/TLS"
        is ConnectException -> "не удалось установить соединение с сервером"
        is HttpStatusException -> "сервер вернул HTTP ${error.status}"
        is JSONException -> "ошибка разбора JSON от сервиса данных: ${error.message}"
        is IllegalStateException -> error.message ?: "ошибка разбора ответа сервера"
        is IOException -> "сетевая ошибка: ${error.message ?: error.javaClass.simpleName}"
        else -> "ошибка обработки ответа: ${error.message ?: error.javaClass.simpleName}"
    }

    private fun cleanHtml(raw: String): String =
        Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString()
            .replace(Regex("""\s+"""), " ")
            .trim()
}
