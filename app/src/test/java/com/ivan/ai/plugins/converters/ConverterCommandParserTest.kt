package com.ivan.ai.plugins.converters

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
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
    @Test fun rejectsUnrelatedOrCompoundRequests() {
        assertNull(ConverterCommandParser.parse("Сколько километров осталось до дома", categories))
        assertNull(ConverterCommandParser.parse("5 кг в фунты и обратно", categories))
    }
}
