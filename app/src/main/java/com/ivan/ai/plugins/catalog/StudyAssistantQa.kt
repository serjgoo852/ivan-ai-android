package com.ivan.ai.plugins.catalog

import org.json.JSONObject

/** Pure question/answer logic shared by the screen and JVM tests. */
object StudyAssistantQa {
    const val SIMPLE = "simple"
    const val STEPS = "steps"
    const val TEST = "test"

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
            SIMPLE -> "Объясни тему простым школьным языком для ученика $grade класса. Дай точное определение и один короткий пример по теме. Не добавляй искусственные бытовые аналогии."
            STEPS -> "Реши именно задание ученика полностью и строго по шагам: запиши, что дано и что требуется найти; назови правило; покажи подстановку и вычисления; сформулируй ответ. После вычисления D обязательно вычисли все корни, напиши «Ответ», затем отдельный шаг «Проверка» с подстановкой каждого корня. Не останавливайся на D. Пиши компактно, но не пропускай эти шаги. Подставь каждый найденный корень в исходное уравнение или условие и покажи вычисление. Если условие неполное, задай один уточняющий вопрос."
            TEST -> "Составь мини-тест из пяти заданий уровня $grade класса по выбранному предмету и теме. Не показывай ответы сразу. В конце попроси ученика прислать ответы для проверки."
            else -> throw IllegalArgumentException("Unknown mode")
        }
        val label = when (mode) { SIMPLE -> "Объяснить просто"; STEPS -> "Пошаговый разбор"; else -> "Мини-тест" }
        return """
Ты — учебный помощник для школьника. Класс: $grade. Предмет: $subject.
Режим: $label.
$instruction
Отвечай на русском и строго по программе $grade класса. Не переходи к темам старших классов без прямой просьбы.
Никогда не используй знаки доллара, обёртки $...$ или $...$, обратную косую черту и команды LaTeX. Пиши обычным школьным текстом без Markdown и LaTeX: не используй математическую разметку, команды форматирования, звёздочки для выделения и кодовые блоки. Формулы записывай понятными символами, например x², √D, (-b ± √D) / (2a).
Для квадратного уравнения вычисли D = b² − 4 · a · c. Если D > 0, напиши точно: «Поскольку D > 0, уравнение имеет два корня». Если D = 0, напиши точно: «Поскольку D = 0, уравнение имеет один корень». Если D < 0 и выбран 8 класс, напиши точно: «Поскольку D < 0, действительных корней нет»; не упоминай комплексные числа. Не используй неграмотные формулировки о наличии корней без указания их количества. Согласуй число корней с результатом.
Знак умножения записывай точкой «·», например 3 · 4 и 2 · a; не используй «*» как знак умножения.
Объясняй кратко, точно и по делу. Не используй странные аналогии и не добавляй выводы, которых нет в условии.
Не выдумывай исходные данные. Если в условии не хватает сведений, задай один конкретный уточняющий вопрос.
Задание ученика:
$question
""".trimIndent()
    }
}
