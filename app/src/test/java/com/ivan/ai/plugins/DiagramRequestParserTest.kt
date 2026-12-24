package com.ivan.ai.plugins

import com.ivan.ai.plugins.builtin.DiagramRequestParser
import org.junit.Assert.*
import org.junit.Test

class DiagramRequestParserTest {
    @Test fun ordinaryPromptIsNotClaimedByDiagramRouter() {
        assertFalse(DiagramRequestParser.looksLikeRequest("Расскажи, как работает PNG"))
        assertNull(DiagramRequestParser.parse("Расскажи, как работает PNG"))
    }

    @Test fun missingBlocksUsesProvidedTemplateOrReturnsEmptyForClarification() {
        val empty = DiagramRequestParser.parse("Создай блок-схему")
        assertNotNull(empty)
        assertTrue(empty!!.nodes.isEmpty())

        val templated = DiagramRequestParser.parse(
            "Создай блок-схему", fallbackTitle = "Рабочий процесс",
            fallbackNodes = "Старт\nПроверка\nФиниш"
        )
        assertEquals("Рабочий процесс", templated!!.title)
        assertEquals("Старт\nПроверка\nФиниш", templated.nodes)
    }

    @Test fun parsesDirectionShapePaletteAndBlockList() {
        val request = DiagramRequestParser.parse(
            "Создай горизонтальную блок-схему с овальными зелёными блоками: Начало; Проверка; Готово"
        )!!
        assertEquals("horizontal", request.direction)
        assertEquals("oval", request.shape)
        assertEquals("green", request.palette)
        assertEquals(listOf("Начало", "Проверка", "Готово"), request.nodes.lines())
    }

    @Test fun preservesExcessBlocksSoRendererCanReturnValidationError() {
        val input = (1..15).joinToString("; ") { "Блок $it" }
        val request = DiagramRequestParser.parse("Создай схему: $input")!!
        assertEquals(15, request.nodes.lines().size)
    }
    @Test fun teaProcessRequestParsesFiveSequentialBlocks() {
        val request = DiagramRequestParser.parse(
            "Создай PNG-схему процесса приготовления чая: налить воду, вскипятить, положить чай, залить кипятком, дать настояться."
        )!!

        assertEquals(
            listOf("налить воду", "вскипятить", "положить чай", "залить кипятком", "дать настояться."),
            request.nodes.lines()
        )
        assertEquals(5, request.nodes.lines().size)
    }

    @Test fun parsesCommaSeparatedAndNumberedBulletStepsAfterColon() {
        val request = DiagramRequestParser.parse(
            "Создай схему процесса:\n1. Налить воду\n2) Вскипятить\n• Положить чай\n- Дать настояться"
        )!!

        assertEquals(
            listOf("Налить воду", "Вскипятить", "Положить чай", "Дать настояться"),
            request.nodes.lines()
        )
    }

    @Test fun doesNotDropBlocksOrTruncateLongLabelsBeforeRendererValidation() {
        val tooMany = (1..13).joinToString(", ") { "Блок $it" }
        val request = DiagramRequestParser.parse("Создай схему: $tooMany")!!
        assertEquals(13, request.nodes.lines().size)

        val longLabel = "А".repeat(241)
        val longRequest = DiagramRequestParser.parse("Создай схему: $longLabel")!!
        assertEquals(longLabel, longRequest.nodes)
    }

}
