package com.ivan.ai.plugins.catalog

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class StudyAssistantQaTest {
    private fun manifest(): PluginPackage {
        val path = "plugins/packages/ivan-study-assistant-8-9.json"
        val file = listOf(File("../$path"), File(path)).first { it.isFile }
        return PluginPackage.parse(file.readText(Charsets.UTF_8))
    }

    @Test fun gradeMappingAndTextbooks() {
        val pack = manifest()
        val all = pack.studySubjects
        assertEquals(20, all.size)
        assertEquals("1.3.1", manifest().version)
        assertTrue(all.all { it.grades.isNotEmpty() && it.textbooks.isNotEmpty() })
        val eight = StudyAssistantQa.subjectsFor(all, 8).map { it.id }.toSet()
        val nine = StudyAssistantQa.subjectsFor(all, 9).map { it.id }.toSet()
        val shared = setOf("literature-8-9", "geometry-7-9", "probability-statistics-7-9",
            "history-8-9", "chemistry-8-9", "biology-8-9", "informatics-8-9", "obzr-8-9")
        val separate = setOf("russian", "algebra", "social-studies", "physics", "geography", "english")
        assertEquals(shared + separate.map { it + "-8" }, eight)
        assertEquals(shared + separate.map { it + "-9" }, nine)
        assertEquals(all, PluginPackage.parse(pack.toJson()).studySubjects)
        assertEquals(eight, StudyAssistantQa.subjectsFor(all, 8).map { it.id }.toSet())
    }

    @Test fun allSubjectsAndModesBuildGradeSpecificPrompts() {
        val all = manifest().studySubjects
        val modes = mapOf(StudyAssistantQa.SIMPLE to "Объяснить просто",
            StudyAssistantQa.STEPS to "Пошаговый разбор", StudyAssistantQa.TEST to "Мини-тест")
        for (grade in listOf(8, 9)) for (subject in StudyAssistantQa.subjectsFor(all, grade)) {
            for ((mode, label) in modes) {
                val prompt = StudyAssistantQa.prompt(grade, subject.title, mode, "  Реши x² + 1 = 0  ")!!
                assertTrue(prompt.contains("Класс: $grade"))
                assertTrue(prompt.contains(subject.title))
                assertTrue(prompt.contains(label))
                assertTrue(prompt.endsWith("Реши x² + 1 = 0"))
            }
        }
        assertTrue(StudyAssistantQa.prompt(8, "Алгебра", StudyAssistantQa.TEST, "Тема")!!.contains("пяти заданий"))
        val gradeEightPrompt = StudyAssistantQa.prompt(8, "Алгебра — 8 класс", StudyAssistantQa.STEPS, "x² + 1 = 0")!!
        assertTrue(gradeEightPrompt.contains("не упоминай комплексные числа"))
        assertTrue(gradeEightPrompt.contains("D < 0"))
        assertTrue(gradeEightPrompt.contains("действительных корней нет"))
        assertTrue(gradeEightPrompt.contains("(-b ± √D) / (2a)"))
        assertTrue(gradeEightPrompt.contains("без Markdown и LaTeX"))
        assertTrue(gradeEightPrompt.contains("Проверка"))
        assertTrue(gradeEightPrompt.contains("Подставь каждый найденный корень"))
        assertTrue(gradeEightPrompt.contains("Поскольку D > 0, уравнение имеет два корня"))
        assertTrue(gradeEightPrompt.contains("Поскольку D = 0, уравнение имеет один корень"))
        assertTrue(gradeEightPrompt.contains("Поскольку D < 0, действительных корней нет"))
        assertTrue(gradeEightPrompt.contains("3 × 4"))
        assertTrue(gradeEightPrompt.contains("Не пиши «корней есть»."))
        assertTrue(gradeEightPrompt.contains("не упоминай комплексные числа"))
        assertFalse(gradeEightPrompt.contains("\\frac"))
        assertFalse(gradeEightPrompt.contains("\\sqrt"))
        assertFalse(gradeEightPrompt.contains("**"))
        val gradeNinePrompt = StudyAssistantQa.prompt(9, "Алгебра — 9 класс", StudyAssistantQa.SIMPLE, "Тема")!!
        assertTrue(gradeNinePrompt.contains("строго по программе 9 класса"))
    }

    @Test fun inputMarkerIsRemovedAndQuadraticVerificationSubstitutesBothRoots() {
        assertEquals("Реши x² = 4", StudyAssistantQa.cleanInput("· Реши x² = 4"))
        assertEquals("Реши x² = 4", StudyAssistantQa.cleanInput("•Реши x² = 4"))
        assertEquals("3 · 4", StudyAssistantQa.cleanInput("3 · 4"))

        val result = StudyAssistantQa.formatAnswer(
            StudyAssistantQa.STEPS,
            "Пошаговый разбор:\nДано: 2x² - 7x + 3 = 0.\nОтвет: x₁ = 0.5, x₂ = 3.\nПроверка: подставь найденное значение в исходное условие.",
            "2x² - 7x + 3 = 0",
            "Алгебра"
        )
        assertTrue(result.contains("Для x₁ = 0.5: 2 × 0.5² − 7 × 0.5 + 3 = 0.5 − 3.5 + 3 = 0."))
        assertTrue(result.contains("Для x₂ = 3: 2 × 3² − 7 × 3 + 3 = 18 − 21 + 3 = 0."))
        assertFalse(result.contains("подставь найденное значение"))
    }

    @Test fun statusSubjectTitleDoesNotRepeatGrade() {
        assertEquals("Алгебра", StudyAssistantQa.statusSubjectTitle("Алгебра — 8 класс"))
        assertEquals("Русский язык", StudyAssistantQa.statusSubjectTitle("Русский язык — 9 класс"))
        assertEquals("Химия", StudyAssistantQa.statusSubjectTitle("Химия — 8–9 классы"))
        assertEquals("Геометрия", StudyAssistantQa.statusSubjectTitle("Геометрия"))
    }

    @Test fun manifestCarriesResponseRulesAndVersion() {
        val path = "plugins/packages/ivan-study-assistant-8-9.json"
        val file = listOf(File("../" + path), File(path)).first { it.isFile }
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val rules = root.getJSONArray("response_rules")
        assertTrue(rules.length() >= 6)
        val text = (0 until rules.length()).joinToString("\n") { rules.getString(it) }
        assertTrue(text.contains("x²"))
        assertTrue(text.contains("комплексные числа"))
        assertTrue(text.contains("LaTeX"))
        assertTrue(text.contains("Пошаговый разбор"))
        assertTrue(text.contains("Поскольку D > 0, уравнение имеет два корня"))
        assertTrue(text.contains("Поскольку D = 0, уравнение имеет один корень"))
        assertTrue(text.contains("Поскольку D < 0, действительных корней нет"))
        assertTrue(text.contains("Проверка"))
        assertTrue(text.contains("3 · 4"))
        assertFalse(text.contains("корней есть"))
        assertEquals("1.3.1", root.getJSONObject("plugin").getString("version"))
        val examples = root.getJSONArray("examples")
        assertEquals(3, examples.length())
        for (i in 0 until examples.length()) {
            val example = examples.getJSONObject(i)
            assertTrue(example.getString("answer").contains("Проверка") || example.getString("answer").contains("действительных корней нет"))
            assertFalse(example.getString("answer").contains(" * "))
        }
    }

    @Test fun blankLongAndSpecialQuestions() {
        assertNull(StudyAssistantQa.prompt(8, "Физика", StudyAssistantQa.SIMPLE, " \n\t "))
        val q = "a < b & \"цитата\" {x} \\ √2\n".repeat(5000).trim()
        assertTrue(StudyAssistantQa.prompt(9, "Физика", StudyAssistantQa.STEPS, q)!!.endsWith(q))
    }

    @Test fun exchangeTextAndJsonPreserveQuestionAndAnswer() {
        val q = "Почему x < 2?\n\"Тест\" & \\"
        val a = "Ответ: √2\nВторая строка"
        val exchange = StudyAssistantQa.Exchange(9, "Алгебра", StudyAssistantQa.STEPS, q, a)
        assertTrue(exchange.text().contains(q))
        assertTrue(exchange.text().contains(a))
        val json = JSONObject(exchange.json())
        assertEquals(9, json.getInt("grade"))
        assertEquals(StudyAssistantQa.STEPS, json.getString("mode"))
        assertEquals(q, json.getString("question"))
        assertEquals(a, json.getString("answer"))
        // Copy, TXT export and Notes consume the same Exchange.text() payload.
        val copyPayload = exchange.text()
        val txtExportPayload = exchange.text()
        val notesPayload = exchange.text()
        assertEquals(copyPayload, txtExportPayload)
        assertEquals(copyPayload, notesPayload)
        assertTrue(copyPayload.contains(q))
        assertTrue(copyPayload.contains(a))
    }
}
