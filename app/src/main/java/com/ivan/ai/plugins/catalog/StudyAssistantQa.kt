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

    fun subjectsFor(subjects: List<StudySubject>, grade: Int): List<StudySubject> {
        require(grade == 8 || grade == 9)
        return subjects.filter { it.grades.isEmpty() || grade in it.grades }
    }

    fun prompt(grade: Int, subject: String, mode: String, input: String): String? {
        require(grade == 8 || grade == 9)
        val question = input.trim()
        if (question.isBlank()) return null
        val instruction = when (mode) {
            SIMPLE -> "Объясни просто, понятным языком для ученика $grade класса. Дай короткое определение, бытовую аналогию и один небольшой пример. Не перегружай терминами."
            STEPS -> "Разбери задание строго по шагам: условие, что требуется найти, правило или формула, подстановка/рассуждение, вычисления и проверка результата. Объясни, почему выполняется каждый шаг."
            TEST -> "Составь мини-тест из пяти заданий уровня $grade класса по теме. Не показывай ответы сразу. В конце попроси ученика прислать ответы для проверки."
            else -> throw IllegalArgumentException("Unknown mode")
        }
        val label = when (mode) { SIMPLE -> "Объяснить просто"; STEPS -> "Пошаговый разбор"; else -> "Мини-тест" }
        return """
Ты — учебный помощник для школьника. Класс: $grade. Предмет: $subject.
Режим: $label.
$instruction
Отвечай на русском. Не выдумывай исходные данные. Если в условии не хватает сведений, задай один конкретный уточняющий вопрос.
Задание ученика:
$question
""".trimIndent()
    }
}
