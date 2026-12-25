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
        assertTrue(all.all { it.grades.isNotEmpty() && it.textbooks.isNotEmpty() })
        val eight = StudyAssistantQa.subjectsFor(all, 8).map { it.id }.toSet()
        val nine = StudyAssistantQa.subjectsFor(all, 9).map { it.id }.toSet()
        val shared = setOf("literature-8-9", "geometry-7-9", "probability-statistics-7-9",
            "history-8-9", "chemistry-8-9", "biology-8-9", "informatics-8-9", "obzr-8-9")
        val separate = setOf("russian", "algebra", "social-studies", "physics", "geography", "english")
        assertEquals(shared + separate.map { "$" + it + "-8" }, eight)
        assertEquals(shared + separate.map { "$" + it + "-9" }, nine)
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
    }
}
