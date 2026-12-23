package com.ivan.ai.plugins.timers

import com.ivan.ai.plugins.catalog.TimerPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerCommandParserTest {
    private val presets = listOf(
        TimerPreset("tea", "Чай", 300),
        TimerPreset("coffee", "Кофе", 240),
        TimerPreset("eggs", "Яйца", 600)
    )

    @Test
    fun recognizesPluralShowTimersBeforeModelRouting() {
        assertEquals(TimerCommand.Status, TimerCommandParser.parse("Покажи таймеры"))
        assertEquals(TimerCommand.Status, TimerCommandParser.parse("Покажи таймеры пожалуйста"))
        assertEquals(TimerCommand.Status, TimerCommandParser.parse("Открой таймеры"))
    }

    @Test
    fun recognizesNumericTimerDuration() {
        assertStart("Поставь таймер на 5 минут", 300_000L)
        assertStart("Запусти таймер на 30 секунд", 30_000L)
        assertStart("Запусти таймер 2 минуты", 120_000L)
    }

    @Test
    fun recognizesRussianNumberWordsWithAndWithoutPreposition() {
        assertStart("Запусти таймер две минуты", 120_000L)
        assertStart("Запусти таймер на две минуты", 120_000L)
        assertStart("Поставь таймер на пять минут", 300_000L)
        assertStart("Запусти таймер одну минуту", 60_000L)
        assertStart("Запусти таймер тридцать пять секунд", 35_000L)
        assertStart("Включи таймер две минуты", 120_000L)
        assertStart("Включи таймера одна минута", 60_000L)
    }

    @Test
    fun recognizesPresetByNameFromInstalledPackage() {
        assertPreset("Запусти таймер чай", "Чай", 300_000L)
        assertPreset("Поставь таймер на кофе", "Кофе", 240_000L)
        assertPreset("Таймер яйца", "Яйца", 600_000L)
        assertPreset("Запусти кофе", "Кофе", 240_000L)
    }

    @Test
    fun parsesTimerIdsForIndependentControls() {
        assertEquals(TimerCommand.Pause(2L), TimerCommandParser.parse("Пауза таймера 2"))
        assertEquals(TimerCommand.Resume(3L), TimerCommandParser.parse("Продолжи таймер №3"))
        assertEquals(TimerCommand.Stop(5L), TimerCommandParser.parse("Останови таймер #5"))
    }

    @Test
    fun doesNotTreatRadioRequestsAsTimerCommands() {
        assertNull(TimerCommandParser.parse("Включи радио", presets))
        assertNull(TimerCommandParser.parse("Включи радио Авторадио", presets))
        assertNull(TimerCommandParser.parse("Включи музыку", presets))
    }

    @Test
    fun bareStartUsesFirstPresetWhenAvailable() {
        assertPreset("Запусти таймер", "Чай", 300_000L)
        assertPreset("Запустить таймер", "Чай", 300_000L)
    }

    @Test
    fun bareStartWithoutPresetsReturnsExplicitPresetListCommand() {
        assertEquals(TimerCommand.ShowPresets(emptyList()), TimerCommandParser.parse("Запустить таймер"))
    }

    private fun assertStart(text: String, expectedMillis: Long) {
        val command = TimerCommandParser.parse(text, presets)
        assertTrue("Expected Start for: $text, got $command", command is TimerCommand.Start)
        val start = command as TimerCommand.Start
        assertEquals(expectedMillis, start.durationMillis)
        val expectedLabel = when (text.lowercase()) {
            "включи таймер две минуты" -> "Две минуты"
            "включи таймера одна минута" -> "Одна минута"
            else -> null
        }
        if (expectedLabel != null) assertEquals(expectedLabel, start.label)
    }

    private fun assertPreset(text: String, title: String, expectedMillis: Long) {
        val command = TimerCommandParser.parse(text, presets)
        assertTrue("Expected preset Start for: $text, got $command", command is TimerCommand.Start)
        command as TimerCommand.Start
        assertEquals(expectedMillis, command.durationMillis)
        assertEquals(title, command.label)
    }
}
