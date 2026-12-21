package com.ivan.ai.plugins

import com.ivan.ai.plugins.radio.RadioPlugin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioPluginTest {
    @Test fun bundledStationsHaveUniqueNamesAndSecureStreams() {
        val stations = RadioPlugin.STATIONS
        assertTrue(stations.size >= 3)
        assertEquals(stations.size, stations.map { it.name }.toSet().size)
        assertTrue(stations.all { it.url.startsWith("https://") })
    }

    @Test fun stationListContainsSelectableNumbersAndGenres() {
        val list = RadioPlugin().stationList()
        assertTrue(list.contains("1. Radio Paradise"))
        assertTrue(list.contains("2. SomaFM Groove Salad"))
        assertTrue(list.contains("3. SomaFM Indie Pop Rocks!"))
        assertTrue(list.contains("номер"))
    }
}