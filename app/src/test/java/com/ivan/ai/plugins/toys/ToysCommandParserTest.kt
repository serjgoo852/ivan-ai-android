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
    @Test fun ignoresUnrelatedPrompts() {
        assertFalse(ToysCommandParser.looksLikeGameRequest("Какая погода сегодня?"))
    }
}
