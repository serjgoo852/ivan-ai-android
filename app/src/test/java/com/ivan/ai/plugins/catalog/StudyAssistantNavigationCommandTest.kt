package com.ivan.ai.plugins.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StudyAssistantNavigationCommandTest {
    @Test fun parsesWrittenAndVoiceOpenTriggers() {
        assertEquals(StudyAssistantNavigationCommand.Action.OPEN,
            StudyAssistantNavigationCommand.parse("Открой учебный помощник"))
        assertEquals(StudyAssistantNavigationCommand.Action.OPEN,
            StudyAssistantNavigationCommand.parse("Запусти, пожалуйста, учебного помощника"))
    }

    @Test fun parsesCloseTriggers() {
        assertEquals(StudyAssistantNavigationCommand.Action.CLOSE,
            StudyAssistantNavigationCommand.parse("Закрой учебный помощник"))
        assertEquals(StudyAssistantNavigationCommand.Action.CLOSE,
            StudyAssistantNavigationCommand.parse("Выйди из учебного помощника"))
    }

    @Test fun ignoresUnrelatedMessages() {
        assertNull(StudyAssistantNavigationCommand.parse("Помоги решить квадратное уравнение"))
        assertNull(StudyAssistantNavigationCommand.parse("Открой плагины"))
        assertNull(StudyAssistantNavigationCommand.parse(""))
    }
}
