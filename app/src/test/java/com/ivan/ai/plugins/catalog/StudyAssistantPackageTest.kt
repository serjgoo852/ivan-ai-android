package com.ivan.ai.plugins.catalog

import org.json.JSONArray
import org.json.JSONObject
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
            {"id":"math","title":"Алгебра — 8 класс","title_en":"Algebra — Grade 8","grades":[8],"textbooks":["Ю. Н. Макарычев — Алгебра, 8 класс"],"note":"Основная линия."},
            {"id":"physics","title":"Физика — 8 класс","title_en":"Physics — Grade 8","grades":[8],"textbooks":["А. В. Пёрышкин — Физика, 8 класс"]}
          ]
        }
    """.trimIndent()

    @Test fun parsesAndSerializesStudySubjects() {
        val pack = PluginPackage.parse(valid)
        assertEquals(PluginPackage.STUDY_ASSISTANT_PLUGIN_ID, pack.id)
        assertEquals(PluginPackage.ENGINE_STUDY_ASSISTANT, pack.engine)
        assertEquals(listOf("math", "physics"), pack.studySubjects.map { it.id })
        assertEquals("Algebra — Grade 8", pack.studySubjects.first().titleEn)
        assertEquals(listOf(8), pack.studySubjects.first().grades)
        assertEquals(listOf("Ю. Н. Макарычев — Алгебра, 8 класс"), pack.studySubjects.first().textbooks)
        assertEquals("Основная линия.", pack.studySubjects.first().note)

        val restored = PluginPackage.parse(pack.toJson())
        assertEquals(pack.studySubjects, restored.studySubjects)
    }

    @Test fun rejectsDuplicateSubjectIds() {
        val invalid = JSONObject(valid).put("subjects", JSONArray()
            .put(JSONObject().put("id", "math").put("title", "Математика"))
            .put(JSONObject().put("id", "math").put("title", "Повтор"))
        ).toString()
        assertThrows(IllegalArgumentException::class.java) { PluginPackage.parse(invalid) }
    }

    @Test fun rejectsEmptySubjectList() {
        val invalid = JSONObject(valid).put("subjects", JSONArray()).toString()
        assertThrows(IllegalArgumentException::class.java) { PluginPackage.parse(invalid) }
    }
}
