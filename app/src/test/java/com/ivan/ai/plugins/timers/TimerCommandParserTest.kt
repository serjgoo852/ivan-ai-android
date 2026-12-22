package com.ivan.ai.plugins.timers

import com.ivan.ai.plugins.catalog.TimerPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerCommandParserTest {
    @Test
    fun recognizesPluralShowTimersBeforeModelRouting() {
        assertEquals(TimerCommand.Status, TimerCommandParser.parse("Покажи таймеры"))
        assertEquals(TimerCommand.Status, TimerCommandParser.parse("Покажи таймеры пожалуйста"))
        assertEquals(TimerCommand.Status, TimerCommandParser.parse("Открой таймеры"))
    }

    @Test
    fun recognizesTimerPresetByName() {
        val presets = listOf(TimerPreset("tea", "Чай", 300))
        val command = TimerCommandParser.parse("Поставь таймер чай", presets)
        assertTrue(command is TimerCommand.Start)
        command as TimerCommand.Start
        assertEquals(300_000L, command.durationMillis)
        assertEquals("Чай", command.label)
    }

    @Test
    fun recognizesNumericTimerDuration() {
        val command = TimerCommandParser.parse("Поставь таймер на 5 минут")
        assertTrue(command is TimerCommand.Start)
        assertEquals(300_000L, (command as TimerCommand.Start).durationMillis)
    }
}
