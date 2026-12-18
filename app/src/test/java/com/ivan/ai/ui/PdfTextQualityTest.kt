package com.ivan.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTextQualityTest {
    @Test
    fun acceptsNormalRussianAndEnglishPdfText() {
        assertTrue(isUsablePdfExtractedText("Посадка картофеля проводится весной при прогревании почвы."))
        assertTrue(isUsablePdfExtractedText("Plant potatoes in spring when the soil has warmed."))
    }

    @Test
    fun rejectsReplacementAndPrivateUseGlyphs() {
        assertFalse(isUsablePdfExtractedText("Посадка картофеля проводится \uFFFD весной."))
        assertFalse(isUsablePdfExtractedText("Посадка картофеля проводится \uE123 весной."))
    }

    @Test
    fun rejectsCommonWindows1251MojibakeFromBrokenPdfFontMaps() {
        assertFalse(isUsablePdfExtractedText("РџСЂРёРјРµСЂ РїРѕСЃР°РґРєРё РєР°СЂС‚РѕС„РµР»СЏ"))
        assertFalse(isUsablePdfExtractedText("ÐŸÑ€Ð¸Ð¼ÐµÑ€ Ð¿Ð¾Ñ�Ð°Ð´ÐºÐ¸"))
    }

    @Test
    fun rejectsSymbolOnlyOrNearlyEmptyPdfText() {
        assertFalse(isUsablePdfExtractedText("◆◆◆◆◆◆◆◆◆◆"))
        assertFalse(isUsablePdfExtractedText("1"))
        assertFalse(isUsablePdfExtractedText("   \n\t "))
    }

    @Test
    fun visualFallbackSelectsFirstBlankOrCorruptedPage() {
        assertEquals(
            1,
            firstPageRequiringVisualFallback(
                listOf("Нормальный текст первой страницы.", "РџСЂРёРјРµСЂ", "Нормальный текст третьей страницы.")
            )
        )
        assertEquals(0, firstPageRequiringVisualFallback(listOf("", "Обычный текст.")))
        assertEquals(null, firstPageRequiringVisualFallback(listOf("Обычный текст.", "Second page text.")))
        val streamedPages = listOf("Обычный текст.", "РџСЂРёРјРµСЂ", "Третий текст.")
        assertEquals(1, firstPageRequiringVisualFallback(streamedPages.size) { streamedPages[it] })
    }
}
