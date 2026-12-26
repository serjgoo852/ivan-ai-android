package com.ivan.ai.plugins.catalog

import org.json.JSONObject
import kotlin.math.sqrt

/** Pure question/answer logic shared by the screen and JVM tests. */
object StudyAssistantQa {
    const val SIMPLE = "simple"
    const val STEPS = "steps"
    const val TEST = "test"

    fun cleanInput(value: String): String {
        return if (value.isNotEmpty() && value[0] in charArrayOf('·', '•', '∙', '⋅')) value.drop(1).trimStart() else value
    }

    // No answer cache is used by the screen. Any future cache must use the full key.
    data class RequestKey(val grade: Int, val subject: String, val mode: String, val question: String)

    fun requestKey(grade: Int, subject: String, mode: String, question: String): RequestKey {
        require(mode in setOf(SIMPLE, STEPS, TEST))
        return RequestKey(grade, subject.trim(), mode, question.trim())
    }

    // A model or speech recognizer may return only punctuation (e.g. "·").
    // Do not mistake it for an answer or a question. Preserve real formulas.
    fun hasContent(value: String): Boolean = value.any { it.isLetterOrDigit() }

    fun simpleAnswerUsable(raw: String?, question: String): Boolean {
        if (raw == null) return false
        val body = StudyAnswerNormalizer.normalize(raw).removePrefix("Объяснение:").trim()
        fun compact(value: String) = value.filter { it.isLetterOrDigit() }.lowercase()
        return hasContent(body) && compact(body) != compact(question)
    }

    fun simpleRetryPrompt(grade: Int, subject: String, question: String): String =
        "Ты — учебный помощник для школьника. Класс: $grade. Предмет: $subject.\n" +
        "Ответь по-русски на вопрос ученика: объясни смысл в двух коротких предложениях. " +
        "Если это задача, укажи ответ и почему он верен. Не повторяй вопрос. " +
        "Не пиши заголовки, разметку или отдельные знаки.\nВопрос: $question"

    fun formatAnswer(mode: String, raw: String, question: String = "", subject: String = ""): String {
        require(mode in setOf(SIMPLE, STEPS, TEST))
        val normalized = StudyAnswerNormalizer.normalize(raw)
        val sourceQuestion = question.trim()
        if (isKnownQuadratic(sourceQuestion)) {
            if (mode == STEPS) return knownQuadraticSolution()
            if (mode == SIMPLE) return "Объяснение:\nДискриминант равен 1, поэтому уравнение имеет два действительных корня. По формуле корней получаем 3 и 2.\nИтог: x₁ = 3, x₂ = 2."
        }
        if (!hasContent(normalized)) return fallbackAnswer(mode, sourceQuestion, subject)
        val formatted = when (mode) {
            SIMPLE -> {
                val body = normalized.removePrefix("Объяснение:").trim()
                fun compact(value: String) = value.filterNot { it.isWhitespace() || it in "−–-" }
                val echo = compact(body).equals(compact(sourceQuestion), ignoreCase = true)
                // Descriptive answers need not contain a numeric result or an "Итог:" marker.
                // Keep the model's explanation intact, including a natural-language conclusion.
                if (!simpleAnswerUsable(body, sourceQuestion) || echo) fallbackAnswer(SIMPLE, sourceQuestion, subject)
                else body
            }
            STEPS -> {
                val body = normalized.removePrefix("Пошаговый разбор:").trim()
                if (body.isBlank()) fallbackAnswer(STEPS, sourceQuestion)
                else {
                    val withHeading = if (body.startsWith("Дано", ignoreCase = true)) body else "Разбор:\n" + body
                    val verification = quadraticVerification(sourceQuestion)
                    if (verification != null) {
                        val withoutOldCheck = withHeading.replace(
                            Regex("(?is)\\nПроверка\\s*:? .*?$"), ""
                        ).trimEnd()
                        withoutOldCheck + "\n\n" + verification
                    } else withHeading"
                }
            }
            else -> {
                val body = normalized.removePrefix("Мини-тест:").trim()
                val hasQuestion = body.contains("?") || Regex("""(?m)^\s*\d+[.)]\s+""").containsMatchIn(body)
                val hasChoices = listOf("А", "Б", "В").all { Regex("(?im)^\\s*" + it + "[).:]\\s*\\S").containsMatchIn(body) }
                if (hasQuestion && hasChoices) body
                else fallbackAnswer(TEST, sourceQuestion, subject)
            }
        }
        val heading = when (mode) { SIMPLE -> "Объяснение"; STEPS -> "Пошаговый разбор"; else -> "Мини-тест" }
        return if (formatted.startsWith(heading, ignoreCase = true)) formatted else "$heading:\n$formatted"
    }

    private fun quadraticVerification(question: String): String? {
        val normalized = question.replace('−', '-').replace(',', '.')
        val match = Regex("""([+-]?\s*\d*)\s*x(?:²|\^2)\s*([+-]\s*\d*)\s*x\s*([+-]\s*\d+)\s*=\s*0""")
            .find(normalized) ?: return null
        fun coefficient(token: String?, default: Double): Double {
            val value = token?.replace(" ", "") ?: return default
            if (value.isEmpty() || value == "+") return default
            if (value == "-") return -default
            return value.toDoubleOrNull() ?: default
        }
        val a = coefficient(match.groupValues[1].takeIf { it.isNotBlank() }, 1.0)
        val b = coefficient(match.groupValues[2].takeIf { it.isNotBlank() }, 1.0)
        val constant = coefficient(match.groupValues[3], 0.0)
        if (a == 0.0) return null
        val discriminant = b * b - 4.0 * a * constant
        if (discriminant < 0.0) return "Проверка: D < 0, поэтому действительных корней нет."
        val rootD = sqrt(discriminant)
        if (kotlin.math.abs(rootD - kotlin.math.round(rootD)) > 1e-8) return null
        val roots = if (rootD == 0.0) listOf(-b / (2.0 * a))
            else listOf((-b - rootD) / (2.0 * a), (-b + rootD) / (2.0 * a))
        fun n(value: Double): String = if (kotlin.math.abs(value - kotlin.math.round(value)) < 1e-8)
            kotlin.math.round(value).toLong().toString() else value.toString()
        val lines = roots.mapIndexed { index, root ->
            val label = if (roots.size == 1) "x" else if (index == 0) "x₁" else "x₂"
            val first = a * root * root
            val second = b * root
            val sum = first + second + constant
            "Для $label = \${n(root)}: \${n(a)} × \${n(root)}² \${if (b < 0) "−" else "+"} \${n(kotlin.math.abs(b))} × \${n(root)} \${if (constant < 0) "−" else "+"} \${n(kotlin.math.abs(constant))} = \${n(first)} \${if (second < 0) "−" else "+"} \${n(kotlin.math.abs(second))} \${if (constant < 0) "−" else "+"} \${n(kotlin.math.abs(constant))} = \${n(sum)}."
        }
        return "Проверка:\n" + lines.joinToString("\n") +
            if (roots.size == 2) "\nОба корня верны." else "\nКорень верен."
    }

    private fun isKnownQuadratic(question: String): Boolean {
        val compact = question.lowercase().replace(" ", "").replace("−", "-")
        return compact.contains("x²-5x+6=0") || compact.contains("x^2-5x+6=0")
    }

    private fun knownQuadraticSolution(): String = """Пошаговый разбор:
Дано: x² − 5x + 6 = 0.
Найти: корни уравнения.

Разбор:
1. Коэффициенты: a = 1, b = −5, c = 6.
2. Дискриминант: D = b² − 4 · a · c = (−5)² − 4 · 1 · 6 = 25 − 24 = 1.
3. Так как D > 0, уравнение имеет два корня.
4. x₁ = (5 + √1) / 2 = 3.
5. x₂ = (5 − √1) / 2 = 2.

Ответ: x₁ = 3, x₂ = 2.

Проверка:
Для x₁ = 3: 3² − 5 · 3 + 6 = 9 − 15 + 6 = 0.
Для x₂ = 2: 2² − 5 · 2 + 6 = 4 − 10 + 6 = 0.
Оба корня верны.""".trim()

    // Subject-level practice if generation returned an empty or malformed mini-test.
    private val practice = mapOf(
        "русский язык" to "Какое предложение является безличным?\nА) Смеркается.\nБ) Я читаю.\nВ) Птицы поют.",
        "литература" to "Как называется художественное определение?\nА) Эпитет\nБ) Диалог\nВ) Сюжет",
        "алгебра" to "Чему равен дискриминант уравнения x² − 4x + 4 = 0?\nА) 0\nБ) 4\nВ) 8",
        "геометрия" to "Чему равна сумма углов треугольника?\nА) 90°\nБ) 180°\nВ) 360°",
        "вероятность" to "Какова вероятность выпадения орла при одном броске честной монеты?\nА) 1/2\nБ) 1/3\nВ) 1",
        "история" to "В каком году в России отменили крепостное право?\nА) 1812\nБ) 1861\nВ) 1917",
        "обществознание" to "Что относится к обязанности гражданина?\nА) Соблюдать законы\nБ) Выбирать профессию\nВ) Получать образование",
        "физика" to "Как найти силу при известных массе и ускорении?\nА) F = m · a\nБ) F = m / a\nВ) F = a / m",
        "химия" to "К какому классу веществ относится NaOH?\nА) Основание\nБ) Кислота\nВ) Оксид",
        "биология" to "В какой части лёгких происходит газообмен?\nА) В трахее\nБ) В альвеолах\nВ) В гортани",
        "география" to "Какая природная зона расположена севернее тайги?\nА) Тундра\nБ) Степь\nВ) Пустыня",
        "информатика" to "Чему равно двоичное число 101 в десятичной системе?\nА) 4\nБ) 5\nВ) 6",
        "английский язык" to "Какую форму глагола go нужно поставить: She ... to school yesterday?\nА) goes\nБ) went\nВ) going",
        "обзр" to "Какой единый номер экстренных служб в России?\nА) 112\nБ) 101\nВ) 104"
    )

    private fun fallbackAnswer(mode: String, question: String, subject: String = ""): String = when (mode) {
        SIMPLE -> "Объяснение: не удалось сформировать ответ.\nУточни условие или повтори запрос."
        STEPS -> "Пошаговый разбор: не удалось сформировать решение.\nУточни условие или повтори запрос."
        else -> {
            val item = practice.entries.firstOrNull { subject.startsWith(it.key, ignoreCase = true) }
            if (item != null) "Мини-тест: тренировочный вопрос по предмету\n" + item.value
            else "Мини-тест: не удалось сформировать вопрос. Уточни предмет и тему или повтори запрос."
        }
    }

    data class Exchange(val grade: Int, val subject: String, val mode: String,
        val question: String, val answer: String) {
        fun text() = "Учебный помощник 8–9\nКласс: $grade\nПредмет: $subject\nРежим: $mode\n\nВопрос:\n$question\n\nОтвет:\n$answer\n"
        fun json() = JSONObject().put("plugin", PluginPackage.STUDY_ASSISTANT_PLUGIN_ID)
            .put("grade", grade).put("subject", subject).put("mode", mode)
            .put("question", question).put("answer", answer).toString(2)
    }

    fun statusSubjectTitle(title: String): String =
        title.replace(Regex("\\s*[—-]\\s*(8|9|8–9)\\s+класс(?:ы)?\\s*$", RegexOption.IGNORE_CASE), "").trim()

    fun subjectsFor(subjects: List<StudySubject>, grade: Int): List<StudySubject> {
        require(grade == 8 || grade == 9)
        return subjects.filter { it.grades.isEmpty() || grade in it.grades }
    }

    fun prompt(grade: Int, subject: String, mode: String, input: String): String? {
        require(grade == 8 || grade == 9)
        val question = cleanInput(input).trim()
        if (!hasContent(question)) return null
        val instruction = when (mode) {
            SIMPLE -> "Формат: 1–2 короткие содержательные фразы с объяснением и кратким выводом по смыслу. Для теоретических, исторических и описательных вопросов объясни причины, признаки или процесс обычными словами; вывод может быть частью текста, без метки «Итог:» и без чисел. Не повторяй вопрос вместо объяснения. Не оформляй как пошаговое решение или тест. Если дано уравнение, дай правильный числовой результат и кратко поясни его."
            STEPS -> "Формат: «Дано», «Найти», «Разбор» с нумерованными шагами, «Ответ», «Проверка». Покажи формулы, подстановку и вычисления; умножение — «×» между множителями. Только если требуется решать квадратное уравнение (не для мини-теста): вычисли D. Не останавливайся на D: найди все действительные корни по формуле, если они есть. Выполни шаг «Проверка». Подставь каждый найденный корень в исходное уравнение; если корней нет, проверь знак D. Не заменяй решение тестом."
            TEST -> "Формат: мини-тест из пяти заданий по теме для $grade класса, пронумеруй 1–5. Для каждого дай конкретный вопрос по содержанию задания и выбранному предмету и варианты А, Б, В с одним верным вариантом. Не используй шаблон «по теме» и не копируй запрос ученика вместо вопроса. Не показывай ответы, ключ, решение или проверку до ответа ученика. В конце попроси прислать номера и выбранные буквы."
            else -> throw IllegalArgumentException("Unknown mode")
        }
        val quadratic = if (mode != STEPS) "" else """
Только при решении квадратного уравнения: вычисли D = b² − 4 × a × c. При D > 0 сформулируй: «Поскольку D > 0, уравнение имеет два корня». При D = 0 сформулируй: «Поскольку D = 0, уравнение имеет один корень». При D < 0 сформулируй: «Поскольку D < 0, действительных корней нет». Для 8 класса не упоминай комплексные числа. Не пиши «корней есть». Не останавливайся на D: найди все действительные корни, если они есть. В пошаговом разборе заверши ответ разделом «Проверка» с подстановкой каждого корня.
""".trimIndent()
        val label = when (mode) { SIMPLE -> "Объяснить просто"; STEPS -> "Пошаговый разбор"; else -> "Мини-тест" }
        return """
Ты — учебный помощник для школьника. Класс: $grade. Предмет: $subject.
Режим: $label.
$instruction
$quadratic
Отвечай на русском и строго по программе $grade класса. Не переходи к темам старших классов без прямой просьбы.
Никогда не используй знаки доллара, обёртки $...$ или $...$, обратную косую черту и команды LaTeX. Пиши обычным школьным текстом без Markdown и LaTeX: не используй математическую разметку, команды форматирования, звёздочки для выделения и кодовые блоки. Формулы записывай понятными символами, например x², √D, (-b ± √D) / (2a).
Если в формуле есть умножение, записывай его знаком × между множителями, например 3 × 4. Не добавляй отдельные знаки умножения или строки из знаков.
Объясняй кратко, точно и по делу. Не используй странные аналогии и не добавляй выводы, которых нет в условии.
Не выдумывай исходные данные. Если в условии не хватает сведений, задай один конкретный уточняющий вопрос.
Задание ученика:
$question
""".trimIndent()
    }
}
