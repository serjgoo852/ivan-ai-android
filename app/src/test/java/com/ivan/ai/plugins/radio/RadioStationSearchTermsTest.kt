package com.ivan.ai.plugins.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioStationSearchTermsTest {
    @Test fun expandsVladivostokToEnglishAndPrimorskyRegion() {
        assertEquals(
            listOf("Владивосток", "Vladivostok", "Приморский край", "Primorsky Krai"),
            RadioStationCatalog.searchTerms("Владивосток")
        )
    }

    @Test fun expandsEnglishVladivostokToRussianAndPrimorskyRegion() {
        assertEquals(
            listOf("Vladivostok", "Владивосток", "Приморский край", "Primorsky Krai"),
            RadioStationCatalog.searchTerms("Vladivostok")
        )
    }

    @Test fun expandsNakhodkaInBothLanguages() {
        val terms = RadioStationCatalog.searchTerms("Находка")
        assertTrue(terms.containsAll(listOf("Находка", "Nakhodka", "Приморский край", "Primorsky Krai")))
    }

    @Test fun expandsPartizanskInBothLanguages() {
        val terms = RadioStationCatalog.searchTerms("Partizansk")
        assertTrue(terms.containsAll(listOf("Partizansk", "Партизанск", "Приморский край", "Primorsky Krai")))
    }

    @Test fun expandsUssuriyskInBothLanguages() {
        val terms = RadioStationCatalog.searchTerms("Уссурийск")
        assertTrue(terms.containsAll(listOf("Уссурийск", "Ussuriysk", "Приморский край", "Primorsky Krai")))
    }

    @Test fun preservesAdditionalWordsInCityQuery() {
        val terms = RadioStationCatalog.searchTerms("радио Владивосток")
        assertEquals("радио Владивосток", terms.first())
        assertTrue(terms.contains("Vladivostok"))
        assertTrue(terms.contains("Primorsky Krai"))
    }

    @Test fun doesNotRewriteUnrecognizedQueries() {
        val terms = RadioStationCatalog.searchTerms("рок музыка")
        assertEquals(listOf("рок музыка"), terms)
    }
}
