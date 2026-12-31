package com.ivan.ai.plugins

import com.ivan.ai.plugins.radio.RadioPlugin
import com.ivan.ai.plugins.radio.RadioStation
import com.ivan.ai.plugins.radio.RadioStationStore
import com.ivan.ai.plugins.radio.RadioStationCatalog
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RadioPluginTest {
    @Test fun exposesExpectedControlTools() {
        val plugin = RadioPlugin()
        assertEquals("builtin.radio", plugin.descriptor.id)
        assertTrue(plugin.descriptor.enabledByDefault)
        assertEquals(setOf("play", "pause", "stop", "next", "previous"), plugin.descriptor.tools.map { it.id }.toSet())
    }
    @Test fun acceptsHttpsStationUrl() {
        assertTrue(RadioStation.isValidStreamUrl("https://example.com/live.mp3"))
    }
    @Test fun rejectsUnsafeOrMalformedStreamUrls() {
        assertFalse(RadioStation.isValidStreamUrl("http://example.com/stream"))
        assertFalse(RadioStation.isValidStreamUrl("javascript:alert(1)"))
        assertFalse(RadioStation.isValidStreamUrl("https://user:pass@example.com/stream"))
    }

    @Test fun importsBothSupportedJsonPackShapes() {
        val array = RadioStationStore.parseJson(
            """[{"name":"Array FM","url":"https://array.example/live","genre":"Jazz"}]"""
        )
        assertEquals("Array FM", array.single().name)
        val objectPack = RadioStationStore.parseJson(
            """{"format":"ivan-radio-stations","stations":[{"name":"Object FM","streamUrl":"https://object.example/live","genre":"Rock"}]}"""
        )
        assertEquals("Object FM", objectPack.single().name)
    }

    @Test fun importsUtf8BomAndStreamUrlInBothPackShapes() {
        val arrayPack = RadioStationStore.parseJson(
            "\uFEFF  \n[{\"name\":\"BOM Array\",\"stream_url\":\"https://array.example/live\"}]"
        )
        assertEquals("BOM Array", arrayPack.single().name)
        assertEquals("https://array.example/live", arrayPack.single().streamUrl)

        val objectPack = RadioStationStore.parseJson(
            "\uFEFF{\"stations\":[{\"name\":\"BOM Object\",\"stream_url\":\"https://object.example/live\"}]}"
        )
        assertEquals("BOM Object", objectPack.single().name)
        assertEquals("https://object.example/live", objectPack.single().streamUrl)
    }

    @Test fun preflightRejectsUnsafeUrlsBeforeNetworkAccess() {
        val httpError = RadioStationCatalog.checkStream("http://radio.example/live")
        assertNotNull(httpError)
        assertTrue(httpError!!.contains("HTTPS"))

        val credentialError = RadioStationCatalog.checkStream("https://user:pass@radio.example/live")
        assertNotNull(credentialError)
        assertTrue(credentialError!!.contains("HTTPS"))
    }

    @Test fun parsesRadioBrowserListAndSkipsUnsupportedHttpStreams() {
        val json = """[
            {"stationuuid":"one","name":"HTTP only","url":"http://radio.example/live","url_resolved":"http://radio.example/live","tags":"russian,pop"},
            {"stationuuid":"two","name":"Европа Плюс","url":"http://radio.example/europe","url_resolved":"https://radio.example/europe","tags":"pop,top40"}
        ]"""
        val stations = RadioStationStore.parseRadioBrowserJson(json)
        assertEquals(1, stations.size)
        assertEquals("Европа Плюс", stations.single().name)
        assertEquals("https://radio.example/europe", stations.single().streamUrl)
        assertTrue(stations.single().genre.contains("pop"))
    }

    @Test fun importsUtf8StationPackFromZip() {
        val json = """[{"title":"ZIP Jazz FM","streamUrl":"https://zip.example/live","tags":["Jazz","Chill"]}]"""
        val archive = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("stations.json"))
                zip.write(("\uFEFF" + json).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }.toByteArray()

        val decoded = RadioStationStore.decodeImportPayload(archive)
        val stations = RadioStationStore.parseJson(decoded)
        assertEquals("ZIP Jazz FM", stations.single().name)
        assertTrue(stations.single().genre.contains("Jazz"))
        assertTrue(stations.single().genre.contains("Chill"))
    }

    @Test fun rejectsZipWithoutStationJson() {
        val archive = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                zip.putNextEntry(ZipEntry("README.txt"))
                zip.write("not a station pack".toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }.toByteArray()
        try {
            RadioStationStore.decodeImportPayload(archive)
            fail("ZIP without a JSON station list must be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun importsTitleAliasAndSearchableTags() {
        val stations = RadioStationStore.parseJson(
            """[{"title":"Title Alias FM","url":"https://title.example/live","tags":["Jazz","Chill"]}]"""
        )
        assertEquals("Title Alias FM", stations.single().name)
        assertTrue(stations.single().genre.contains("Jazz"))
        assertTrue(stations.single().genre.contains("Chill"))
    }

    @Test fun rejectsEmptyOrUnsafeJsonStationPacks() {
        try {
            RadioStationStore.parseJson("""[{"name":"Unsafe","url":"http://example.com/live"}]""")
            fail("HTTP stream URLs must be rejected")
        } catch (_: IllegalArgumentException) { }
        try {
            RadioStationStore.parseJson("""{"stations":[]}""")
            fail("Empty packs must be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun catalogSearchMatchesIndividualHashtagsAndTags() {
        assertTrue(RadioStationCatalog.matchesSearchQuery(
            "Jazz FM", "chillout, downtempo", "#downtempo"
        ))
    }

    @Test fun catalogSearchMatchesMultipleWordsRegardlessOfOrder() {
        assertTrue(RadioStationCatalog.matchesSearchQuery(
            "Русская Дискотека", "dance, pop", "дискотека русская"
        ))
    }

    @Test fun catalogSearchNormalizesYoToEAndIgnoresCase() {
        assertTrue(RadioStationCatalog.matchesSearchQuery(
            "Ёлка FM", "Новогодняя музыка", "ЕЛКА"
        ))
        assertTrue(RadioStationCatalog.matchesSearchQuery(
            "ROCK RADIO", "Alternative", "rock"
        ))
    }

    @Test fun catalogSearchIncludesUrlAndIdFieldsAndRejectsMissingMatches() {
        assertTrue(RadioStationCatalog.matchesSearchQuery(
            "Local FM",
            "Jazz",
            "stream example",
            listOf("https://radio.example/stream", "station-example")
        ))
        assertTrue(RadioStationCatalog.matchesSearchQuery(
            "Local FM",
            "Jazz",
            "metadata icecast",
            listOf("https://meta.example/metadata", "ICECAST_JSON")
        ))
        assertFalse(RadioStationCatalog.matchesSearchQuery(
            "Jazz FM", "smooth jazz", "русская дискотека"
        ))
    }

    @Test fun catalogSearchIncludesImportedDescriptionCategoryGroupCountryAndLanguage() {
        val station = RadioStationStore.parseJson(
            """[{"name":"Field FM","url":"https://field.example/live","description":"regional news","category":"talk","group":"local","country":"Slovakia","language":"Slovak","source":"manual"}]"""
        ).single()
        assertTrue(RadioStationCatalog.matchesSearchQuery(
            station.name, station.genre, "slovak regional talk local",
            listOf(station.searchMetadata)
        ))
    }

    @Test fun catalogSearchIncludesRadioBrowserCountryAndLanguage() {
        val station = RadioStationStore.parseRadioBrowserJson(
            """[{"name":"Country FM","url":"https://country.example/live","country":"Slovakia","language":"Slovak","tags":"news"}]"""
        ).single()
        assertTrue(RadioStationCatalog.matchesSearchQuery(
            station.name, station.genre, "slovakia slovak",
            listOf(station.searchMetadata)
        ))
    }

    @Test fun catalogSearchKeepsHashtagAndNewYearSynonyms() {
        assertTrue(RadioStationCatalog.matchesSearchQuery(
            "Christmas Radio", "holiday, winter", "#christmas"
        ))
        assertTrue(RadioStationCatalog.matchesSearchQuery(
            "Winter FM", "new year, christmas", "новогоднее"
        ))
    }

    @Test fun deduplicatesByCanonicalUrlAndNormalizedStationName() {
        val first = RadioStation("1", "Авторадио Минск", "https://RADIO.example/live/", userAdded = false)
        val sameUrl = RadioStation("2", "Другая подпись", "https://radio.example/live", userAdded = true)
        val sameName = RadioStation("3", "Авторадио-Минск", "https://mirror.example/stream")
        val unique = RadioStation("4", "Европа Плюс", "https://europe.example/live")
        assertEquals(listOf(first, unique), RadioStationStore.deduplicate(listOf(first, sameUrl, sameName, unique)))
    }
}
