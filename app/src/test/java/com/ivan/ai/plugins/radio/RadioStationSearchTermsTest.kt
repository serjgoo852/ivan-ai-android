package com.ivan.ai.plugins.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioStationSearchTermsTest {
    @Test fun mapsPrimorskyKraiToVerifiedVladivostokStationNameSearch() {
        assertEquals(
            listOf("Владивосток"),
            RadioStationCatalog.primorskyKraiCityTerms("приморский край")
        )
        assertEquals(
            listOf("Владивосток"),
            RadioStationCatalog.primorskyKraiCityTerms("primorsky krai")
        )
        assertTrue(RadioStationCatalog.primorskyKraiCityTerms("хабаровский край").isEmpty())
        assertEquals(
            listOf("Приморский край", "Владивосток"),
            RadioStationCatalog.searchTerms("Приморский край")
        )
    }

    @Test fun expandsKemerovoOblastAndKuzbassIntoCatalogRegionSpellings() {
        val expected = listOf("Кемеровская область", "Kemerovskaja oblast'", "Kemerovo Oblast", "Kemerovo Region", "Kuzbass")
        assertEquals(expected, RadioStationCatalog.searchTerms("Кемеровская область"))
        assertEquals(
            listOf("КЕМЕРОВСКАЯ ОБЛАСТЬ", "Kemerovskaja oblast'", "Kemerovo Oblast", "Kemerovo Region", "Kuzbass"),
            RadioStationCatalog.searchTerms("  КЕМЕРОВСКАЯ ОБЛАСТЬ  ")
        )
        assertEquals(
            listOf("Кузбасс", "Kemerovskaja oblast'", "Kemerovo Oblast", "Kemerovo Region", "Kuzbass"),
            RadioStationCatalog.searchTerms("Кузбасс")
        )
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
