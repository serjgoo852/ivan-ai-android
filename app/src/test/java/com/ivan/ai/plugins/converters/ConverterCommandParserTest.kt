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

    @Test fun onlyRecognizesKnownUnitPairsWhenPluginIsNotInstalled() {
        assertTrue(ConverterCommandParser.looksLikeConversionRequest("10 км в мили"))
        assertNull(ConverterCommandParser.parse("Сколько километров осталось до дома", categories))
        assertNull(ConverterCommandParser.parse("5 кг в фунты и обратно", categories))
        assertTrue(!ConverterCommandParser.looksLikeConversionRequest("5 человек в доме"))
    }
}
