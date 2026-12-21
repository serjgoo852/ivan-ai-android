package com.ivan.ai.plugins

import com.ivan.ai.plugins.catalog.PluginPackage
import com.ivan.ai.plugins.radio.RadioPlugin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioPluginTest {
    @Test fun bundledStationsHaveUniqueNamesAndSecureStreams() {
        val stations = RadioPlugin.DEFAULT_STATIONS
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

    @Test fun separatelyInstalledRadioPackageParsesStations() {
        val json = """{
          "id":"radio.internet",
          "title":"Интернет-радио",
          "description":"Список интернет-станций",
          "version":"1.0.0",
          "engine":"radio_stream",
          "stations":[
            {"name":"Test Radio","genre":"Jazz","url":"https://radio.example/stream"}
          ]
        }"""
        val pack = PluginPackage.parse(json)
        assertEquals(PluginPackage.ENGINE_RADIO, pack.engine)
        assertEquals("Test Radio", pack.stations.single().name)
    }

    @Test(expected = IllegalArgumentException::class)
    fun radioPackageRejectsInsecureStreamUrl() {
        PluginPackage.parse("""{
          "id":"radio.internet",
          "title":"Интернет-радио",
          "description":"Список интернет-станций",
          "version":"1.0.0",
          "engine":"radio_stream",
          "stations":[{"name":"Unsafe","genre":"Test","url":"http://radio.example/stream"}]
        }""")
    }
}
