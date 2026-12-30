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
    @Test fun acceptsHttpAndHttpsStationUrls() {
        assertTrue(RadioStation.isValidStreamUrl("http://example.com/live.mp3"))
        assertTrue(RadioStation.isValidStreamUrl("https://example.com/live.mp3"))
    }
    @Test fun rejectsUnsafeOrMalformedStreamUrls() {
        assertFalse(RadioStation.isValidStreamUrl("javascript:alert(1)"))
        assertFalse(RadioStation.isValidStreamUrl("file:///etc/passwd"))
        assertFalse(RadioStation.isValidStreamUrl("ftp://example.com/stream"))
        assertFalse(RadioStation.isValidStreamUrl("https://user:pass@example.com/stream"))
        assertFalse(RadioStation.isValidStreamUrl("http:///missing-host/stream"))
        assertFalse(RadioStation.isValidStreamUrl("https://example.com:99999/stream"))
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

    @Test fun preflightRejectsCredentialUrlsBeforeNetworkAccess() {
        val credentialError = RadioStationCatalog.checkStream("https://user:pass@radio.example/live")
        assertNotNull(credentialError)
    }

    @Test fun parsesRadioBrowserListKeepsHttpAndPrefersResolvedHttpsUrl() {
        val json = """[
            {"stationuuid":"one","name":"HTTP only","url":"http://radio.example/live","url_resolved":"http://radio.example/live","tags":"russian,pop"},
            {"stationuuid":"two","name":"Европа Плюс","url":"http://radio.example/europe","url_resolved":"https://radio.example/europe","tags":"pop,top40"}
        ]"""
        val stations = RadioStationStore.parseRadioBrowserJson(json)
        assertEquals(2, stations.size)
        val httpStation = stations.single { it.name == "HTTP only" }
        assertEquals("http://radio.example/live", httpStation.streamUrl)
        val resolvedStation = stations.single { it.name == "Европа Плюс" }
        assertEquals("https://radio.example/europe", resolvedStation.streamUrl)
        assertTrue(resolvedStation.genre.contains("pop"))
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

    @Test fun acceptsHttpStationPacksAndRejectsUnsafeOrEmptyPacks() {
        val httpPack = RadioStationStore.parseJson(
            """[{"name":"HTTP FM","url":"http://example.com/live"}]"""
        )
        assertEquals("http://example.com/live", httpPack.single().streamUrl)

        try {
            RadioStationStore.parseJson("""[{"name":"Unsafe","url":"javascript:alert(1)"}]""")
            fail("Unsafe stream URLs must be rejected")
        } catch (_: IllegalArgumentException) { }
        try {
            RadioStationStore.parseJson("""{"stations":[]}""")
            fail("Empty packs must be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun deduplicatesByCanonicalUrlAndNormalizedStationName() {
        val first = RadioStation("1", "Авторадио Минск", "https://RADIO.example/live/", userAdded = false)
        val sameUrl = RadioStation("2", "Другая подпись", "https://radio.example/live", userAdded = true)
        val sameName = RadioStation("3", "Авторадио-Минск", "https://mirror.example/stream")
        val unique = RadioStation("4", "Европа Плюс", "https://europe.example/live")
        assertEquals(listOf(first, unique), RadioStationStore.deduplicate(listOf(first, sameUrl, sameName, unique)))
    }
}
