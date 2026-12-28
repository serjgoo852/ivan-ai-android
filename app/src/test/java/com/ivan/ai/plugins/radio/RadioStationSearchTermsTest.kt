package com.ivan.ai.plugins.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioStationSearchTermsTest {
    @Test fun expandsVladivostokToEnglishCatalogueSpelling() {
        assertEquals(listOf("Владивосток", "Vladivostok"), RadioStationCatalog.searchTerms("Владивосток"))
    }

    @Test fun expandsNakhodkaToEnglishCatalogueSpelling() {
        assertEquals(listOf("Находка", "Nakhodka"), RadioStationCatalog.searchTerms("Находка"))
    }

    @Test fun expandsPartizanskToEnglishCatalogueSpelling() {
        assertEquals(listOf("Партизанск", "Partizansk"), RadioStationCatalog.searchTerms("Партизанск"))
    }

    @Test fun expandsUssuriyskToEnglishCatalogueSpelling() {
        assertEquals(listOf("Уссурийск", "Ussuriysk"), RadioStationCatalog.searchTerms("Уссурийск"))
    }

    @Test fun preservesAdditionalWordsInCityQuery() {
        assertEquals(listOf("радио Владивосток", "Vladivostok"), RadioStationCatalog.searchTerms("радио Владивосток"))
    }

    @Test fun doesNotRewriteUnrecognizedQueries() {
        val terms = RadioStationCatalog.searchTerms("рок музыка")
        assertEquals(listOf("рок музыка"), terms)
        assertTrue(terms.first().contains("рок"))
    }
}
