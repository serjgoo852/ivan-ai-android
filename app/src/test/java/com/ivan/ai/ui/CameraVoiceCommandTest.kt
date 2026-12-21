package com.ivan.ai.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraVoiceCommandTest {
    @Test
    fun recognizesCommonRussianCameraLaunchPhrases() {
        listOf(
            "Включи камеру",
            "Включить камеру",
            "Открой камеру",
            "Открыть камеру",
            "Запусти камеру",
            "Запустить камеру",
            "Покажи камеру",
            "Включи, пожалуйста, камеру",
            "Камеру включи",
            "Давай включим камеру"
        ).forEach { phrase ->
            assertTrue("Should recognize: $phrase", CameraVoiceCommand.isOpenCameraCommand(phrase))
        }
    }

    @Test
    fun ignoresOrdinaryQuestionsAndUnrelatedSpeech() {
        listOf(
            "Какая камера лучше для съёмки?",
            "Расскажи, как устроена камера телефона",
            "Я купил новую камеру",
            "Включи фонарик",
            "",
            "   "
        ).forEach { phrase ->
            assertFalse("Should not treat as command: $phrase", CameraVoiceCommand.isOpenCameraCommand(phrase))
        }
    }

    @Test
    fun normalizesYoAndCaseWhenMatchingCommands() {
        assertTrue(CameraVoiceCommand.isOpenCameraCommand("ОТКРОЙ КАМЕРУ"))
        assertTrue(CameraVoiceCommand.isOpenCameraCommand("Включи видеокамеру"))
    }
}
