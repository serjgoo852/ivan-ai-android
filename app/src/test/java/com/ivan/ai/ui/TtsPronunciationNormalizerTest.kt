package com.ivan.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsPronunciationNormalizerTest {
    private val acute = "\u0301"
    @Test fun normalizesAllTwentySeedWords() {
        val cases = listOf(
            "звонит" to ("звони"+acute+"т"), "договор" to ("догово"+acute+"р"),
            "каталог" to ("катало"+acute+"г"), "жалюзи" to ("жалюзи"+acute),
            "красивее" to ("краси"+acute+"вее"), "торты" to ("то"+acute+"рты"),
            "средства" to ("сре"+acute+"дства"), "ходатайство" to ("хода"+acute+"тайство"),
            "щавель" to ("щаве"+acute+"ль"), "квартал" to ("кварта"+acute+"л"),
            "цемент" to ("цеме"+acute+"нт"), "облегчить" to ("облегчи"+acute+"ть"),
            "включит" to ("включи"+acute+"т"), "принял" to ("при"+acute+"нял"),
            "занята" to ("занята"+acute), "свёкла" to "свёкла",
            "шарфы" to ("ша"+acute+"рфы"), "диспансер" to ("диспансе"+acute+"р"),
            "обеспечение" to ("обеспе"+acute+"чение"), "эксперт" to ("экспе"+acute+"рт")
        )
        cases.forEach { (src, expected) -> assertEquals(src,expected,TtsPronunciationNormalizer.normalize(src).speech_text) }
    }
    @Test fun resolvesEightHomographsWithClearContexts() {
        val cases = listOf(
            "Крепость и башня возвышались рядом с замок." to ("за"+acute+"мок"),
            "Его страдание и боль превратились в мука." to ("му"+acute+"ка"),
            "Карта и география напечатаны в атлас." to ("а"+acute+"тлас"),
            "Печень и тело — важный орган." to ("о"+acute+"рган"),
            "Слёзы заставили меня рыдать, я плачу." to ("пла"+acute+"чу"),
            "Лес и орехи привлекли белки." to ("бе"+acute+"лки"),
            "Цена высокая, стоит дорого — это стоит." to ("сто"+acute+"ит"),
            "Грядка, лук и чеснок дали стрелки." to ("стрелки"+acute)
        )
        cases.forEach { (src, expected) ->
            val result=TtsPronunciationNormalizer.normalize(src)
            assertTrue(result.applied_rule_ids.any { it.startsWith("RU-HOMO-") })
            assertTrue(result.speech_text.contains(expected))
        }
    }
    @Test fun skipsAllEightHomographsWithoutSufficientUnambiguousContext() {
        listOf("замок стоял.","У двери рядом с крепостью был замок.","мука была рядом.","атлас лежал на столе.","орган стоял в комнате.","я плачу.","белки были рядом.","стрелки лежали рядом.").forEach { src ->
            val result=TtsPronunciationNormalizer.normalize(src)
            assertEquals(src,result.speech_text)
            assertTrue(result.normalization_status==NormalizationStatus.ambiguous_skipped || result.normalization_status==NormalizationStatus.unchanged)
        }
    }
    @Test fun keepsOriginalAndCreatesSeparateSpeechText() {
        val original="звонит и договор."
        val result=TtsPronunciationNormalizer.normalize(original)
        assertEquals(original,result.original_text)
        assertEquals("звони"+acute+"т и догово"+acute+"р.",result.speech_text)
        assertEquals("ru-tts-pronunciation-1.0.0",result.dictionary_version)
        assertEquals(listOf("RU-SEED-01","RU-SEED-02"),result.applied_rule_ids)
        assertEquals(NormalizationStatus.normalized,result.normalization_status)
    }
    @Test fun doesNotReplaceSubstringsInsideWordsOrProtectedContent() {
        val src="договорённость, дозвонит, преддоговор, xзвонит, 2026-12-13, https://example.com/договор"
        assertEquals(src,TtsPronunciationNormalizer.normalize(src).speech_text)
    }
    @Test fun handlesSentenceInitialCaseWithoutChangingProperNamesOrCode() {
        val tick=String(charArrayOf(96.toChar()))
        val raw="Звонит Иван. "+tick+"договор"+tick
        val cleaned="Звонит Иван. договор"
        assertEquals("Звони"+acute+"т Иван. договор",TtsPronunciationNormalizer.normalize(cleaned,protectedSource=raw).speech_text)
    }
    @Test fun isIdempotentAndHasUnsupportedEngineNoOp() {
        val first=TtsPronunciationNormalizer.normalize("звонит")
        assertEquals(first.speech_text,TtsPronunciationNormalizer.normalize(first.speech_text).speech_text)
        val noOp=TtsPronunciationNormalizer.normalize("звонит",supportsStressMarks=false)
        assertEquals("звонит",noOp.speech_text)
        assertEquals(NormalizationStatus.unsupported_engine,noOp.normalization_status)
    }
}
