package com.ivan.ai.plugins.catalog

import org.junit.Assert.*
import org.junit.Test

class StudyAssistantChatRouterTest {
    @Test fun dictationOnlyEditsDraftUntilConfirmed() {
        for (phrase in listOf("Учебник", "Открой учебник", "Назад в чат")) {
            val draft = mutableListOf<String>()
            assertTrue(StudyAssistantChatRouter.onDictation(phrase) { draft.add(it) })
            assertEquals(listOf(phrase), draft)
            var opened = 0
            var closed = 0
            assertTrue(StudyAssistantChatRouter.onSubmit(draft.single(),
                { opened++ }, { closed++ }))
            assertEquals(if (phrase == "Назад в чат") 0 else 1, opened)
            assertEquals(if (phrase == "Назад в чат") 1 else 0, closed)
        }
    }

    @Test fun typedCommandsDispatchAndOrdinaryTextDoesNot() {
        for (phrase in listOf("учебник", "Открой учебник!", "Учёба",
            "Открой помощник", "Помощник 8–9")) {
            var opened = 0
            assertTrue(StudyAssistantChatRouter.onSubmit(phrase, { opened++ }, { fail("close") }))
            assertEquals(1, opened)
        }
        for (phrase in listOf("закрой учебник", "назад в чат")) {
            var closed = 0
            assertTrue(StudyAssistantChatRouter.onSubmit(phrase, { fail("open") }, { closed++ }))
            assertEquals(1, closed)
        }
        assertFalse(StudyAssistantChatRouter.onSubmit("Мне нужен учебник по алгебре",
            { fail("open") }, { fail("close") }))
        assertFalse(StudyAssistantChatRouter.onDictation(" ") { fail("blank") })
    }
}
