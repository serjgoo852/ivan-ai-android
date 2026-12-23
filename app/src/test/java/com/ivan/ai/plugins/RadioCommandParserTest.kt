package com.ivan.ai.plugins

import com.ivan.ai.plugins.radio.RadioCommand
import com.ivan.ai.plugins.radio.RadioCommandParser
import org.junit.Assert.*
import org.junit.Test

class RadioCommandParserTest {
    @Test fun parsesBasicPlaybackCommands() {
        assertEquals(RadioCommand.Play(), RadioCommandParser.parse("включи радио"))
        assertEquals(RadioCommand.Play(), RadioCommandParser.parse("включай радио"))
        assertEquals(RadioCommand.Play(), RadioCommandParser.parse("ВКЛЮЧАЙ   РАДИО"))
        assertEquals(RadioCommand.Play("авторадио"), RadioCommandParser.parse("подключи радио авторадио"))
        assertEquals(RadioCommand.Play("авторадио"), RadioCommandParser.parse("подключай радио авторадио"))
        assertEquals(RadioCommand.Stop, RadioCommandParser.parse("выключи радио"))
        assertEquals(RadioCommand.Next, RadioCommandParser.parse("следующее радио"))
        assertEquals(RadioCommand.Previous, RadioCommandParser.parse("предыдущее радио"))
        assertEquals(RadioCommand.Pause, RadioCommandParser.parse("пауза"))
    }
    @Test fun parsesStationName() {
        assertEquals(RadioCommand.Play("radio paradise"), RadioCommandParser.parse("радио Radio Paradise"))
        assertEquals(RadioCommand.Play("radio paradise"), RadioCommandParser.parse("Включи радио Radio Paradise"))
        assertEquals(RadioCommand.Play("radio paradise"), RadioCommandParser.parse("Включай радио Radio Paradise"))
        assertEquals(RadioCommand.Play("radio paradise"), RadioCommandParser.parse("Иван, включи радио Radio Paradise!"))
        assertEquals(RadioCommand.Play(), RadioCommandParser.parse("Включи радио"))
    }
    @Test fun numericStationIndexesAreNotRadioCommands() {
        assertNull(RadioCommandParser.parse("включи радио 1"))
        assertNull(RadioCommandParser.parse("радио 12"))
    }
    @Test fun treatsAssistantNameAsAddressNotStation() {
        assertEquals(RadioCommand.Play("ваня"), RadioCommandParser.parse("Включи радио Ваня"))
        assertEquals(RadioCommand.Play(), RadioCommandParser.parse("Ваня, включи радио"))
        assertEquals(RadioCommand.Play("radio paradise"), RadioCommandParser.parse("Иван, включи радио Radio Paradise"))
    }
    @Test fun doesNotClaimGenericDeviceCommandsAsRadio() {\n        assertNull(RadioCommandParser.parse("включи свет"))\n        assertNull(RadioCommandParser.parse("включи музыку"))\n        assertNull(RadioCommandParser.parse("поставь будильник"))\n    }\n    @Test fun ignoresOrdinaryPrompts() {
        assertNull(RadioCommandParser.parse("какая сегодня погода"))
        assertNull(RadioCommandParser.parse("расскажи о музыке"))
    }
}
