package com.ivan.ai.plugins.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioStationSearchTermsTest {
    @Test fun keepsAnyRussianCityQueryWithoutHardCodedCityList() {
        assertEquals(listOf("Казань"), RadioStationCatalog.searchTerms("Казань"))
        assertEquals(listOf("Владивосток"), RadioStationCatalog.searchTerms("Владивосток"))
        assertEquals(listOf("Йошкар-Ола"), RadioStationCatalog.searchTerms("Йошкар-Ола"))
    }

    @Test fun keepsAnyEnglishCityQueryWithoutHardCodedCityList() {
        assertEquals(listOf("Prague"), RadioStationCatalog.searchTerms("Prague"))
        assertEquals(listOf("New York"), RadioStationCatalog.searchTerms("New York"))
        assertEquals(listOf("Vladivostok"), RadioStationCatalog.searchTerms("Vladivostok"))
    }

    @Test fun preservesStationNamesAndGenreTagsAsEntered() {
        assertEquals(listOf("Радио Максимум"), RadioStationCatalog.searchTerms("Радио Максимум"))
        assertEquals(listOf("jazz"), RadioStationCatalog.searchTerms("jazz"))
        assertEquals(listOf("electronic dance"), RadioStationCatalog.searchTerms("electronic dance"))
    }

    @Test fun trimsWhitespaceAndRejectsBlankSearchTerms() {
        assertEquals(listOf("Berlin"), RadioStationCatalog.searchTerms("  Berlin  "))
        assertTrue(RadioStationCatalog.searchTerms("   ").isEmpty())
    }
}
