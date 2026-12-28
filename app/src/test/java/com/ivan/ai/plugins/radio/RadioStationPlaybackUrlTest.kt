package com.ivan.ai.plugins.radio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioStationPlaybackUrlTest {
    @Test fun acceptsVerifiedRadioDachaHttpCatalogueStreams() {
        assertTrue(
            RadioStation.isValidPlaybackUrl(
                "Радио дача",
                "http://listen13.vdfm.ru:8000/dacha"
            )
        )
        assertTrue(
            RadioStation.isValidPlaybackUrl(
                "Радио Дача Калуга 105.6 FM",
                "http://online2.gkvr.ru:8000/dacha_klg_64.aac"
            )
        )
    }

    @Test fun acceptsVerifiedRadioVanyaHttpRegionalStreams() {
        assertTrue(
            RadioStation.isValidPlaybackUrl(
                "РАДИО ВАНЯ",
                "https://icecast-radiovanya.cdnvideo.ru/radiovanya"
            )
        )
        assertTrue(
            RadioStation.isValidPlaybackUrl(
                "Радио Ваня Великий Новгород 106.8 FM",
                "http://nov.rlnk.ru:8000/radio.vanya"
            )
        )
    }

    @Test fun keepsHttpsAsDefaultAndRejectsArbitraryHttp() {
        assertTrue(RadioStation.isValidStreamUrl("https://example.com/live"))
        assertFalse(RadioStation.isValidStreamUrl("http://listen13.vdfm.ru:8000/dacha"))
        assertFalse(
            RadioStation.isValidPlaybackUrl(
                "Радио Дача",
                "http://untrusted.example/live"
            )
        )
        assertFalse(
            RadioStation.isValidPlaybackUrl(
                "Неизвестная станция",
                "http://listen13.vdfm.ru:8000/dacha"
            )
        )
    }


    @Test fun parsesVerifiedRadioDachaHttpCatalogueEntryAndRejectsUnknownHttpHost() {
        val parsed = RadioStationStore.parseRadioBrowserJson(
            """[
                {"name":"Радио дача","url_resolved":"http://listen13.vdfm.ru:8000/dacha","codec":"MP3"},
                {"name":"Чужая станция","url_resolved":"http://untrusted.example/live","codec":"MP3"}
            ]"""
        )
        assertTrue(parsed.any { it.name == "Радио дача" && it.streamUrl == "http://listen13.vdfm.ru:8000/dacha" })
        assertFalse(parsed.any { it.name == "Чужая станция" })
    }

    @Test fun endpointDiagnosticsShowHostAndPathWithoutQuerySecrets() {
        assertTrue(
            RadioStreamResolver.endpointLabel("http://listen13.vdfm.ru:8000/dacha?token=secret") ==
                "listen13.vdfm.ru:8000/dacha"
        )
        assertTrue(RadioStreamResolver.endpointLabel("https://example.com/live") == "example.com/live")
    }

    @Test fun rejectsHttpUrlsWithCredentialsOrUnknownHosts() {
        assertFalse(
            RadioStation.isValidPlaybackUrl(
                "Радио Дача",
                "http://user:pass@listen13.vdfm.ru:8000/dacha"
            )
        )
        assertFalse(
            RadioStation.isValidPlaybackUrl(
                "Радио Ваня",
                "http://example.org:8000/live"
            )
        )
    }
}
