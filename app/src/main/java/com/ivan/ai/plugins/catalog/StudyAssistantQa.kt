package com.ivan.ai.plugins.catalog

import org.json.JSONObject

/** Pure question/answer logic shared by the screen and JVM tests. */
object StudyAssistantQa {
    const val SIMPLE = "simple"
    const val STEPS = "steps"
    const val TEST = "test"

    // No answer cache is used by the screen. Any future cache must use the full key.
    data class RequestKey(val grade: Int, val subject: String, val mode: String, val question: String)

    fun requestKey(grade: Int, subject: String, mode: String, question: String): RequestKey {
        require(mode in setOf(SIMPLE, STEPS, TEST))
        return RequestKey(grade, subject.trim(), mode, question.trim())
    }

    fun formatAnswer(mode: String, raw: String): String {
        require(mode in setOf(SIMPLE, STEPS, TEST))
        val normalized = StudyAnswerNormalizer.normalize(raw)
        if (normalized.isBlank()) return normalized
        val heading = when (mode) {
            SIMPLE -> "Объяснение"
            STEPS -> "Пошаговый разбор"
            else -> "Мини-тест"
        }
        return if (normalized.startsWith(heading, ignoreCase = true)) normalized
            else "$heading:\n$normalized"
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
        val question = input.trim()
        if (question.isBlank()) return null
        val instruction = when (mode) {
            SIMPLE -> "Формат: короткое объяснение простыми словами, один наглядный пример и строка «Итог:». Не оформляй как пошаговое решение или тест. Если дано уравнение, дай правильный результат и кратко поясни его."
            STEPS -> "Формат: «Дано», «Найти», «Разбор» с нумерованными шагами, «Ответ», «Проверка». Покажи формулы, подстановку и вычисления; умножение — «·». Только если требуется решать квадратное уравнение (не для мини-теста): вычисли D. Не останавливайся на D: найди все действительные корни по формуле, если они есть. Выполни шаг «Проверка». Подставь каждый найденный корень в исходное уравнение; если корней нет, проверь знак D. Не заменяй решение тестом."
            TEST -> "Формат: мини-тест из пяти заданий по теме для $grade класса, пронумеруй 1–5. Для каждого дай вопрос и варианты А, Б, В с одним верным вариантом. Не показывай ответы, ключ, решение или проверку до ответа ученика. В конце попроси прислать номера и выбранные буквы."
            else -> throw IllegalArgumentException("Unknown mode")
        }
        val quadratic = if (mode == TEST) "" else """
Только при решении квадратного уравнения: вычисли D = b² − 4 · a · c. При D > 0 сформулируй: «Поскольку D > 0, уравнение имеет два корня». При D = 0 сформулируй: «Поскольку D = 0, уравнение имеет один корень». При D < 0 сформулируй: «Поскольку D < 0, действительных корней нет». Для 8 класса не упоминай комплексные числа. Не пиши «корней есть». Не останавливайся на D: найди все действительные корни, если они есть. В пошаговом разборе заверши ответ разделом «Проверка» с подстановкой каждого корня.
""".trimIndent()
        val label = when (mode) { SIMPLE -> "Объяснить просто"; STEPS -> "Пошаговый разбор"; else -> "Мини-тест" }
        return """
Ты — учебный помощник для школьника. Класс: $grade. Предмет: $subject.
Режим: $label.
$instruction
$quadratic
Отвечай на русском и строго по программе $grade класса. Не переходи к темам старших классов без прямой просьбы.
Никогда не используй знаки доллара, обёртки $...$ или $...$, обратную косую черту и команды LaTeX. Пиши обычным школьным текстом без Markdown и LaTeX: не используй математическую разметку, команды форматирования, звёздочки для выделения и кодовые блоки. Формулы записывай понятными символами, например x², √D, (-b ± √D) / (2a).
Знак умножения записывай точкой «·», например 3 · 4 и 2 · a; не используй «*» как знак умножения.
Объясняй кратко, точно и по делу. Не используй странные аналогии и не добавляй выводы, которых нет в условии.
Не выдумывай исходные данные. Если в условии не хватает сведений, задай один конкретный уточняющий вопрос.
Задание ученика:
$question
""".trimIndent()
    }
}
