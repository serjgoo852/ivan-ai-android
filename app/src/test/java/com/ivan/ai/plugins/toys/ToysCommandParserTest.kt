package com.ivan.ai.plugins.toys

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToysCommandParserTest {
    @Test fun recognizesTetrisInRussianAndEnglish() {
        assertTrue(ToysCommandParser.looksLikeGameRequest("Запусти Тетрис"))
        assertTrue(ToysCommandParser.looksLikeGameRequest("Play Tetris"))
        assertEquals("tetris", ToysCommandParser.gameId("Хочу тетрис"))
    }
    @Test fun defaultsGenericToysRequestToWolfAndEggs() {
        assertTrue(ToysCommandParser.looksLikeGameRequest("Открой игрушки"))
        assertEquals("wolf_eggs", ToysCommandParser.gameId("Запусти игру"))
        assertEquals("wolf_eggs", ToysCommandParser.gameId("Волк и яйца"))
    }
    @Test fun routesSpiderSolitaireRussianVoiceAndTextVariants() {
        listOf("Паук", "П-сеанс-паук", "Открой паука", "Запусти паука", "Открыть паука", "Пасьянс паук", "Пасьянс-паук", "Запусти пасьянс-паук").forEach {
            assertTrue("Expected Spider Solitaire intent for: $it", ToysCommandParser.looksLikeGameRequest(it))
            assertEquals("spider_solitaire", ToysCommandParser.gameId(it))
        }
    }
    @Test fun ignoresUnrelatedPrompts() {
        assertFalse(ToysCommandParser.looksLikeGameRequest("Какая погода сегодня?"))
    }
}
