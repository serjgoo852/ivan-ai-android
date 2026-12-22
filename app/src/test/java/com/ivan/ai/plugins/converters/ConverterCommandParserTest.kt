package com.ivan.ai.plugins.converters

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConverterCommandParserTest {
    private val categories = listOf(
        ConverterCategory("length", "Длина", listOf(
            ConverterUnit("km", "Километр", "км", listOf("километр", "километра", "километров", "километры"), 1000.0),
            ConverterUnit("mi", "Миля", "ми", listOf("миля", "мили", "миль"), 1609.344)
        )),
        ConverterCategory("mass", "Масса", listOf(
            ConverterUnit("kg", "Килограмм", "кг", listOf("килограмм", "килограмма", "килограммов", "килограммы"), 1.0),
            ConverterUnit("lb", "Фунт", "фунт", listOf("фунт", "фунта", "фунтов", "фунты"), 0.45359237)
        )),
        ConverterCategory("speed", "Скорость", listOf(
            ConverterUnit("ms", "Метр в секунду", "м/с", listOf("метр в секунду", "метров в секунду"), 1.0),
            ConverterUnit("kmh", "Километр в час", "км/ч", listOf("километр в час", "километров в час", "километры в час"), 1.0 / 3.6)
        )),
        ConverterCategory("temperature", "Температура", listOf(
            ConverterUnit("f", "Фаренгейт", "°F", listOf("фаренгейт", "фаренгейта"), 5.0 / 9.0, -160.0 / 9.0),
            ConverterUnit("c", "Цельсий", "°C", listOf("цельсий", "цельсия"), 1.0)
        )),
        ConverterCategory("time", "Время", listOf(
            ConverterUnit("week", "Неделя", "нед", listOf("неделя", "недели", "недель", "week", "weeks"), 604800.0),
            ConverterUnit("day", "Сутки", "сут", listOf("сутки", "суток", "день", "дня", "дней", "дни"), 86400.0)
        ))
    )

    @Test fun parsesRussianConversionWithPrefixAndDecimalComma() {
        val command = ConverterCommandParser.parse("Переведи 5,5 кг в фунты", categories)
        assertNotNull(command)
        assertEquals(5.5, command!!.value, 0.0)
        assertEquals("kg", command.fromUnit.id)
        assertEquals("lb", command.toUnit.id)
    }

    @Test fun parsesShortNaturalConversionWithoutVerb() {
        val command = ConverterCommandParser.parse("10 км в мили", categories)
        assertNotNull(command)
        assertEquals("km", command!!.fromUnit.id)
        assertEquals("mi", command.toUnit.id)
    }

    @Test fun parsesMultiwordSpeedAliasesContainingTheWordIn() {
        val command = ConverterCommandParser.parse("20 метров в секунду в километры в час", categories)
        assertNotNull(command)
        assertEquals("ms", command!!.fromUnit.id)
        assertEquals("kmh", command.toUnit.id)
    }

    @Test fun parses180FToCelsiusAndUsesTemperatureOffset() {
        val command = ConverterCommandParser.parse("180 °F в °C", categories)
        assertNotNull(command)
        assertEquals("f", command!!.fromUnit.id)
        assertEquals("c", command.toUnit.id)
        assertEquals(82.2222222222, ConverterEngine.convert(command.value, command.fromUnit, command.toUnit), 0.0000001)
    }

    @Test fun parsesTwoWeeksToDaysAsFourteenDays() {
        val command = ConverterCommandParser.parse("2 недели в дни", categories)
        assertNotNull(command)
        assertEquals("week", command!!.fromUnit.id)
        assertEquals("day", command.toUnit.id)
        assertEquals(14.0, ConverterEngine.convert(command.value, command.fromUnit, command.toUnit), 0.0)
    }

    @Test fun onlyRecognizesKnownUnitPairsWhenPluginIsNotInstalled() {
        assertTrue(ConverterCommandParser.looksLikeConversionRequest("10 км в мили"))
        assertNull(ConverterCommandParser.parse("Сколько километров осталось до дома", categories))
        assertNull(ConverterCommandParser.parse("5 кг в фунты и обратно", categories))
        assertTrue(!ConverterCommandParser.looksLikeConversionRequest("5 человек в доме"))
    }
}
