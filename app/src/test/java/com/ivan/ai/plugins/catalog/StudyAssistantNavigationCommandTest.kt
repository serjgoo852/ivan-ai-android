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
            "Открой мне учебник",
            "Открой, пожалуйста, учебник",
            "Запусти учебный помощник",
            "Запусти учебного помощника",
            "Учебник",
            "Учёба",
            "Открой помощник",
            "Помощник 8–9",
            "Помощник восемь девять",
            "Запусти, пожалуйста, учебного помощника"
        ).forEach { phrase ->
            assertEquals("open: $phrase", StudyAssistantNavigationCommand.Action.OPEN,
                StudyAssistantNavigationCommand.parse(phrase))
        }
    }

    @Test fun parsesRepeatedVoiceSegmentsAndPoliteWrappers() {
        listOf(
            "Иван, открой учебник",
            "Ну открой учебный помощник пожалуйста",
            "Открой учебник открой учебник",
            "Закрой учебник закрой учебник"
        ).forEachIndexed { index, phrase ->
            val expected = if (index == 3) StudyAssistantNavigationCommand.Action.CLOSE
                else StudyAssistantNavigationCommand.Action.OPEN
            assertEquals("voice transcript: $phrase", expected,
                StudyAssistantNavigationCommand.parse(phrase))
        }
    }

    @Test fun parsesEveryCloseAndReturnAlias() {
        listOf(
            "Закрой учебник",
            "Закрой помощник",
            "Закрой учебный помощник",
            "Закрой учебного помощника",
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
            "Покажи учебник",
            ""
        ).forEach { phrase ->
            assertNull("unexpected command: $phrase", StudyAssistantNavigationCommand.parse(phrase))
        }
    }
}
