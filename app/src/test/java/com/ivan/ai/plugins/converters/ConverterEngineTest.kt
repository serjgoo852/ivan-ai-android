package com.ivan.ai.plugins.converters

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ConverterEngineTest {
    @Test fun convertsKilometresToMilesUsingBaseFactor() {
        val km = ConverterUnit("km", "Километр", "км", listOf("километр", "километры"), 1000.0)
        val mile = ConverterUnit("mi", "Миля", "ми", listOf("мили", "миля"), 1609.344)
        assertEquals(6.2137119224, ConverterEngine.convert(10.0, km, mile), 0.0000001)
    }
    @Test fun appliesTemperatureOffsets() {
        val f = ConverterUnit("f", "Фаренгейт", "°F", listOf("фаренгейт", "фаренгейта"), 5.0 / 9.0, -160.0 / 9.0)
        val c = ConverterUnit("c", "Цельсий", "°C", listOf("цельсий", "цельсия"), 1.0)
        assertEquals(0.0, ConverterEngine.convert(32.0, f, c), 0.0000001)
    }
    @Test fun converts180FToApproximately82Point22C() {
        val fahrenheit = ConverterUnit("f", "Фаренгейт", "°F", emptyList(), 5.0 / 9.0, -160.0 / 9.0)
        val celsius = ConverterUnit("c", "Цельсий", "°C", emptyList(), 1.0)
        assertEquals(82.2222222222, ConverterEngine.convert(180.0, fahrenheit, celsius), 0.0000001)
    }

    @Test fun convertsTwoWeeksToFourteenDays() {
        val week = ConverterUnit("week", "Неделя", "нед", listOf("неделя", "недели", "недель"), 604800.0)
        val day = ConverterUnit("day", "Сутки", "сут", listOf("день", "дня", "сутки"), 86400.0)
        assertEquals(14.0, ConverterEngine.convert(2.0, week, day), 0.0)
    }

    @Test fun distinguishesBinaryDataUnits() {
        val kib = ConverterUnit("kib", "Кибибайт", "КиБ", listOf("кибибайт"), 1024.0)
        val byte = ConverterUnit("b", "Байт", "Б", listOf("байт", "байты"), 1.0)
        assertEquals(1024.0, ConverterEngine.convert(1.0, kib, byte), 0.0)
    }
    @Test fun rejectsInvalidFactorsAndNonFiniteInputs() {
        val invalid = ConverterUnit("bad", "Плохая", "x", emptyList(), 0.0)
        val valid = ConverterUnit("ok", "Нормальная", "y", emptyList(), 1.0)
        assertThrows(IllegalArgumentException::class.java) { ConverterEngine.convert(1.0, invalid, valid) }
        assertThrows(IllegalArgumentException::class.java) { ConverterEngine.convert(Double.POSITIVE_INFINITY, valid, valid) }
    }
}
