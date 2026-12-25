package com.ivan.ai.plugins.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StudyAssistantPackageTest {
    private val valid = """
        {
          "format": "ivan-plugin-pack",
          "plugin": {
            "id": "ivan.plugin.study-assistant-8-9",
            "name": "Учебный помощник 8–9",
            "description": "Помощь школьникам.",
            "version": "1.0.0",
            "engine": "study_assistant"
          },
          "subjects": [
            {"id":"math","title":"Математика / алгебра","title_en":"Math / Algebra"},
            {"id":"physics","title":"Физика","title_en":"Physics"}
          ]
        }
    """.trimIndent()

    @Test fun parsesAndSerializesStudySubjects() {
        val pack = PluginPackage.parse(valid)
        assertEquals(PluginPackage.STUDY_ASSISTANT_PLUGIN_ID, pack.id)
        assertEquals(PluginPackage.ENGINE_STUDY_ASSISTANT, pack.engine)
        assertEquals(listOf("math", "physics"), pack.studySubjects.map { it.id })
        assertEquals("Math / Algebra", pack.studySubjects.first().titleEn)

        val restored = PluginPackage.parse(pack.toJson())
        assertEquals(pack.studySubjects, restored.studySubjects)
    }

    @Test fun rejectsDuplicateSubjectIds() {
        val invalid = valid.replace(
            """{"id":"physics","title":"Физика","title_en":"Physics"}""",
            """{"id":"math","title":"Повтор","title_en":"Duplicate"}"""
        )
        assertThrows(IllegalArgumentException::class.java) { PluginPackage.parse(invalid) }
    }

    @Test fun rejectsEmptySubjectList() {
        val invalid = valid.replace(
            """"subjects": [
            {"id":"math","title":"Математика / алгебра","title_en":"Math / Algebra"},
            {"id":"physics","title":"Физика","title_en":"Physics"}
          ]""",
            """"subjects": []"""
        )
        assertThrows(IllegalArgumentException::class.java) { PluginPackage.parse(invalid) }
    }
}
