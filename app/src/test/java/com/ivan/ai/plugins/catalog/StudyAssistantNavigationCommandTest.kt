package com.ivan.ai.plugins.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StudyAssistantNavigationCommandTest {
    @Test fun parsesEveryOpenAliasForTextAndVoice() {
        listOf(
            "Открой учебный помощник",
            "Открой учебного помощника",
            "Открой учебник",
            "Учебник",
            "Учёба",
            "Открой помощник",
            "Помощник 8–9",
            "Запусти, пожалуйста, учебного помощника"
        ).forEach { phrase ->
            assertEquals("open: $phrase", StudyAssistantNavigationCommand.Action.OPEN,
                StudyAssistantNavigationCommand.parse(phrase))
        }
    }

    @Test fun parsesEveryCloseAndReturnAlias() {
        listOf(
            "Закрой учебник",
            "Закрой помощник",
            "Закрой учебный помощник",
            "Назад в чат",
            "Верни чат"
        ).forEach { phrase ->
            assertEquals("close: $phrase", StudyAssistantNavigationCommand.Action.CLOSE,
                StudyAssistantNavigationCommand.parse(phrase))
        }
    }

    @Test fun ordinaryChatPhrasesNeverTriggerNavigation() {
        listOf(
            "Помоги решить квадратное уравнение",
            "Мне нужен учебник по алгебре",
            "Сегодня учёба была сложной",
            "Помощник, объясни тему",
            "Открой плагины",
            "Вернись к решению задачи",
            "Закрой окно с ответом",
            ""
        ).forEach { phrase ->
            assertNull("unexpected command: $phrase", StudyAssistantNavigationCommand.parse(phrase))
        }
    }
}
