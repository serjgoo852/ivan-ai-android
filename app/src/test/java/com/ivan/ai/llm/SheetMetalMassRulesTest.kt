package com.ivan.ai.plugins

import com.ivan.ai.llm.SheetMetalMassRules
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetMetalMassRulesTest {
    @Test fun convertsThreeByThreeMetresAndPointOneMillimetresBeforeCalculating() {
        val answer = SheetMetalMassRules.answerFor("Рассчитай вес стального листа 3×3 м при толщине 0,1 мм")
        assertTrue(answer!!.contains("Масса листа: 7,07 кг"))
        assertTrue(answer.contains("Размеры в метрах: 3 м × 3 м; толщина: 0,0001 м"))
        assertTrue(answer.contains("Объём: 0,0009 м³"))
        assertTrue(answer.contains("0,0009 м³ × 7850 кг/м³ = 7,065 кг"))
        assertTrue(!answer.contains("8000 кг"))
    }

    @Test fun convertsThreeHundredMillimetreSquareSheetAndPointOneMillimetres() {
        val answer = SheetMetalMassRules.answerFor("Посчитай массу листа металла 300×300 мм при 0,1 мм")
        assertTrue(answer!!.contains("Масса листа: 0,07 кг"))
        assertTrue(answer.contains("Размеры в метрах: 0,3 м × 0,3 м; толщина: 0,0001 м"))
        assertTrue(answer.contains("Объём: 0,000009 м³"))
        assertTrue(answer.contains("0,000009 м³ × 7850 кг/м³ = 0,07065 кг"))
    }

    @Test fun asksForMissingThicknessAndDimensionsInsteadOfGuessing() {
        assertTrue(SheetMetalMassRules.answerFor("Сколько весит стальной лист 300×300 мм")!!
            .contains("Укажите толщину листа с единицей"))
        assertTrue(SheetMetalMassRules.answerFor("Сколько весит лист стали толщиной 0,1 мм")!!
            .contains("укажите длину и ширину с единицами"))
    }

    @Test fun asksForDensityForExplicitNonSteelMaterial() {
        assertTrue(SheetMetalMassRules.answerFor("Рассчитай массу алюминиевого листа 300×300 мм толщиной 0,1 мм")!!
            .contains("Укажите плотность этого материала в кг/м³"))
    }

    @Test fun respectsAnExplicitDensityInsteadOfTheSteelDefault() {
        val answer = SheetMetalMassRules.answerFor(
            "Рассчитай массу листа металла 1×1 м толщиной 1 мм, плотность материала 8000 кг/м³"
        )
        assertTrue(answer!!.contains("Заданная плотность материала: 8000 кг/м³"))
        assertTrue(answer.contains("Масса листа: 8 кг"))
    }

    @Test fun rejectsZeroExplicitDensityInsteadOfFallingBackToSteel() {
        val answer = SheetMetalMassRules.answerFor(
            "Рассчитай массу листа металла 1×1 м толщиной 1 мм, плотность материала 0 кг/м³"
        )
        assertTrue(answer!!.contains("Плотность должна быть положительным числом"))
    }

    @Test fun ignoresUnrelatedArithmeticAndNonSheetQuestions() {
        assertTrue(SheetMetalMassRules.answerFor("Сколько весит стальной болт?") == null)
        assertTrue(SheetMetalMassRules.answerFor("3×3 м при 0,1 мм") == null)
    }
}
