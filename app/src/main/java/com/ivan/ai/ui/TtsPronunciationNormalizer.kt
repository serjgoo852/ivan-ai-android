package com.ivan.ai.ui

internal data class TtsPronunciationResult(
    val original_text: String,
    val speech_text: String,
    val dictionary_version: String,
    val applied_rule_ids: List<String>,
    val normalization_status: NormalizationStatus
)
internal enum class NormalizationStatus { unchanged, normalized, ambiguous_skipped, unsupported_engine }

/** Local speech-only lexicon. Never mutates ChatMessage.content or conversation history. */
internal object TtsPronunciationNormalizer {
    const val DICTIONARY_VERSION = "ru-tts-pronunciation-1.0.0"
    private data class Entry(val id: String, val surface: String, val spoken: String)
    private data class Variant(val spoken: String, val hints: List<String>)
    private data class Homograph(val id: String, val surface: String, val variants: List<Variant>)

    private val seeds = listOf(
        Entry("RU-SEED-01","звонит","звони́т"), Entry("RU-SEED-02","договор","догово́р"),
        Entry("RU-SEED-03","каталог","катало́г"), Entry("RU-SEED-04","жалюзи","жалюзи́"),
        Entry("RU-SEED-05","красивее","краси́вее"), Entry("RU-SEED-06","торты","то́рты"),
        Entry("RU-SEED-07","средства","сре́дства"), Entry("RU-SEED-08","ходатайство","хода́тайство"),
        Entry("RU-SEED-09","щавель","щаве́ль"), Entry("RU-SEED-10","квартал","кварта́л"),
        Entry("RU-SEED-11","цемент","цеме́нт"), Entry("RU-SEED-12","облегчить","облегчи́ть"),
        Entry("RU-SEED-13","включит","включи́т"), Entry("RU-SEED-14","принял","при́нял"),
        Entry("RU-SEED-15","занята","занята́"), Entry("RU-SEED-16","свёкла","свёкла"),
        Entry("RU-SEED-17","шарфы","ша́рфы"), Entry("RU-SEED-18","диспансер","диспансе́р"),
        Entry("RU-SEED-19","обеспечение","обеспе́чение"), Entry("RU-SEED-20","эксперт","экспе́рт")
    )
    private val homographs = listOf(
        Homograph("RU-HOMO-01","замок",listOf(Variant("за́мок",listOf("крепость","башня","дворец")),Variant("замо́к",listOf("дверь","ключ","запереть")))),
        Homograph("RU-HOMO-02","мука",listOf(Variant("му́ка",listOf("страдание","боль")),Variant("мука́",listOf("тесто","хлеб","выпечка")))),
        Homograph("RU-HOMO-03","атлас",listOf(Variant("а́тлас",listOf("карта","география")),Variant("атла́с",listOf("ткань","шёлк","платье")))),
        Homograph("RU-HOMO-04","орган",listOf(Variant("о́рган",listOf("печень","тело","учреждение")),Variant("орга́н",listOf("музыка","собор","клавиши")))),
        Homograph("RU-HOMO-05","плачу",listOf(Variant("пла́чу",listOf("слёзы","рыдать")),Variant("плачу́",listOf("деньги","счёт","оплата")))),
        Homograph("RU-HOMO-06","белки",listOf(Variant("бе́лки",listOf("лес","орехи","хвост")),Variant("белки́",listOf("питание","жиры","организм")))),
        Homograph("RU-HOMO-07","стоит",listOf(Variant("сто́ит",listOf("рублей","цена","дорого")),Variant("стои́т",listOf("стол","рядом","у двери")))),
        Homograph("RU-HOMO-08","стрелки",listOf(Variant("стре́лки",listOf("часы","циферблат")),Variant("стрелки́",listOf("лук","чеснок","грядка"))))
    )
    private val longestFirstTokens = (seeds.map { it.surface } + homographs.map { it.surface }).distinct().sortedByDescending { it.length }
    private val words = Regex("[\\p{L}]+")
    private val urls = Regex("(?i)\\b(?:https?://|www\\.)\\S+")
    private val emails = Regex("(?i)\\b[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}\\b")
    private val code = Regex("(?s)\\x60{3}.*?\\x60{3}|\\x60[^\\x60\\n]*\\x60")

    fun normalize(originalText: String, supportsStressMarks: Boolean = true, protectedSource: String = originalText): TtsPronunciationResult {
        if (!supportsStressMarks) return TtsPronunciationResult(originalText,originalText,DICTIONARY_VERSION,emptyList(),NormalizationStatus.unsupported_engine)
        val protectedRanges = (urls.findAll(originalText).map { it.range } + emails.findAll(originalText).map { it.range }).toList()
        val protectedCodeWords = code.findAll(protectedSource).flatMap { block -> words.findAll(block.value).map { it.value.lowercase() } }.toSet()
        val protectedEmailWords = emails.findAll(protectedSource).flatMap { email -> words.findAll(email.value).map { it.value.lowercase() } }.toSet()
        val applied = linkedSetOf<String>()
        var ambiguous = false
        val out = StringBuilder(originalText.length + 16)
        var cursor = 0
        words.findAll(originalText).forEach { m ->
            out.append(originalText,cursor,m.range.first)
            val word = m.value
            val key = word.lowercase()
            val prev = originalText.getOrNull(m.range.first - 1)
            val next = originalText.getOrNull(m.range.last + 1)
            val embedded = prev?.let { it.isLetterOrDigit() || it == '_' } == true || next?.let { it.isLetterOrDigit() || it == '_' } == true
            val protected = protectedRanges.any { m.range.first <= it.last && m.range.last >= it.first }
            val capitalized = word.firstOrNull()?.isUpperCase() == true
            val sentenceInitialSeed = capitalized && isSentenceInitial(originalText, m.range.first) && word.drop(1).any { it.isLowerCase() } && seeds.any { it.surface == key }
            val replacement = if (embedded || protected || key in protectedCodeWords || key in protectedEmailWords || (capitalized && !sentenceInitialSeed)) null else {
                resolve(key,originalText,m.range,applied)?.let { value -> if (sentenceInitialSeed) value.replaceFirstChar { it.uppercase() } else value }
                    .also { if (it == null && homographs.any { h -> h.surface == key }) ambiguous = true }
            }
            out.append(replacement ?: word)
            cursor = m.range.last + 1
        }
        out.append(originalText,cursor,originalText.length)
        val speech = out.toString()
        val status = when { speech != originalText -> NormalizationStatus.normalized; ambiguous -> NormalizationStatus.ambiguous_skipped; else -> NormalizationStatus.unchanged }
        return TtsPronunciationResult(originalText,speech,DICTIONARY_VERSION,applied.toList(),status)
    }

    private fun isSentenceInitial(source: String, tokenStart: Int): Boolean {
        val prefix = source.substring(0, tokenStart)
        val boundary = maxOf(prefix.lastIndexOf('.'), prefix.lastIndexOf('!'), prefix.lastIndexOf('?'))
        return prefix.substring(boundary + 1).isBlank()
    }

    private fun resolve(key: String, source: String, range: IntRange, applied: MutableSet<String>): String? {
        if (longestFirstTokens.firstOrNull { it == key } == null) return null
        val seed = seeds.firstOrNull { it.surface == key }
        if (seed != null) { if (seed.spoken == seed.surface) return null; applied += seed.id; return seed.spoken }
        val item = homographs.firstOrNull { it.surface == key } ?: return null
        val start = maxOf(source.lastIndexOf('.',range.first-1),source.lastIndexOf('!',range.first-1),source.lastIndexOf('?',range.first-1),source.lastIndexOf('\n',range.first-1))+1
        val ends = listOf(source.indexOf('.',range.last+1),source.indexOf('!',range.last+1),source.indexOf('?',range.last+1),source.indexOf('\n',range.last+1)).filter { it >= 0 }
        val end = ends.minOrNull() ?: source.length
        val context = source.substring(start,end).lowercase().replace('ё','е')
        val scores = item.variants.map { v -> v.hints.count { hint ->
            val h = hint.lowercase().replace('ё','е')
            Regex("(?<![\\p{L}])" + Regex.escape(h) + "(?![\\p{L}])").containsMatchIn(context)
        } }
        val best = scores.indices.maxByOrNull { scores[it] } ?: return null
        val top = scores[best]
        val runnerUp = scores.indices.filter { it != best }.maxOfOrNull { scores[it] } ?: 0
        if (top < 2 || top - runnerUp < 2) return null
        applied += item.id
        return item.variants[best].spoken
    }
}
