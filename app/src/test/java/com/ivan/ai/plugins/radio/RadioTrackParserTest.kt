package com.ivan.ai.plugins.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioTrackParserTest {
    @Test fun parsesArtistAndTitle() {
        val result = RadioTrackParser.parse("Radio", "Artist - Song")
        assertEquals("Artist", result.artist); assertEquals("Song", result.title)
        assertEquals("Artist — Song", result.trackLabel)
    }
    @Test fun parsesTitleWithoutArtist() {
        val result = RadioTrackParser.parse("Radio", "Song only")
        assertEquals(null, result.artist); assertEquals("Song only", result.title)
    }
    @Test fun emptyMetadataDoesNotRetainOldTrack() {
        val result = RadioTrackParser.parse("Radio", " ")
        assertFalse(result.hasTrack); assertEquals("Тег недоступен", result.trackLabel)
    }
    @Test fun parsesIcyStreamTitleWithDoubleQuotes() {
        val result = RadioTrackParser.parseIcyBlock("Radio", """StreamTitle="Artist - Song";""")
        assertEquals("Artist", result.artist)
        assertEquals("Song", result.title)
    }

    @Test fun parsesIcyStreamTitleWithSingleQuotesAndCaseInsensitiveKey() {
        val result = RadioTrackParser.parseIcyBlock("Radio", "streamtitle='Artist - Song';")
        assertEquals("Artist", result.artist)
        assertEquals("Song", result.title)
    }

    @Test fun missingIcyStreamTitleProducesEmptyMetadata() {
        assertFalse(RadioTrackParser.parseIcyBlock("Radio", "StreamUrl='x';").hasTrack)
    }

    @Test fun parsesIcyTitleWithLeadingWhitespaceAndUnquotedValue() {
        val result = RadioTrackParser.parseIcyBlock("Radio", "  StreamTitle = Artist - Song;")
        assertEquals("Artist", result.artist)
        assertEquals("Song", result.title)
    }

    @Test fun parsesIcyTitleWithoutArtistSeparator() {
        val result = RadioTrackParser.parseIcyBlock("Radio", "StreamTitle='Instrumental';")
        assertEquals(null, result.artist)
        assertEquals("Instrumental", result.title)
        assertTrue(result.hasTrack)
    }

    @Test fun parsesIcyTitleWhenServerOmitsTrailingSemicolon() {
        val result = RadioTrackParser.parseIcyBlock("Radio", "StreamTitle='Artist - Song'")
        assertEquals("Artist", result.artist)
        assertEquals("Song", result.title)
    }

    @Test fun parsesUnquotedIcyTitleWhenServerOmitsTrailingSemicolon() {
        val result = RadioTrackParser.parseIcyBlock("Radio", "StreamTitle=Artist - Song")
        assertEquals("Artist", result.artist)
        assertEquals("Song", result.title)
    }

    @Test fun parsesUtf8IcyMetadataWithoutMojibake() {
        val payload = "StreamTitle='Моя группа - Песня';".toByteArray(Charsets.UTF_8)
        val result = RadioTrackParser.parseIcyBytes("Radio", payload)
        assertEquals("Моя группа", result.artist)
        assertEquals("Песня", result.title)
    }

    @Test fun parsesLegacyLatin1IcyMetadata() {
        val payload = "StreamTitle='Björk - Jóga';".toByteArray(Charsets.ISO_8859_1)
        val result = RadioTrackParser.parseIcyBytes("Radio", payload)
        assertEquals("Björk", result.artist)
        assertEquals("Jóga", result.title)
    }

    @Test fun parsesLegacyWindows1251RussianIcyMetadata() {
        val charset = java.nio.charset.Charset.forName("windows-1251")
        val payload = "StreamTitle='Моя группа - Русская песня';".toByteArray(charset)
        val result = RadioTrackParser.parseIcyBytes("Radio", payload)
        assertEquals("Моя группа", result.artist)
        assertEquals("Русская песня", result.title)
    }

    @Test fun emptyTrackUpdateDoesNotEraseLastValidTrack() {
        RadioPlaybackState.clearTrack()
        RadioPlaybackState.publishTrack("Artist", "Song")
        RadioPlaybackState.publishTrack(null, null)
        assertEquals("Artist", RadioPlaybackState.current().artist)
        assertEquals("Song", RadioPlaybackState.current().title)
    }

    @Test fun explicitTrackClearRemovesPreviousStationMetadata() {
        RadioPlaybackState.publishTrack("Previous Artist", "Previous Song")
        RadioPlaybackState.clearTrack()
        assertFalse(RadioPlaybackState.current().hasTrack)
        assertEquals("", RadioPlaybackState.current().artist)
        assertEquals("", RadioPlaybackState.current().title)
    }

    @Test fun stationPackKeepsOptionalJsonMetadataConfiguration() {
        val stations = RadioStationStore.parseJson(
            """{"format":"ivan-radio-stations","version":1,"stations":[{"id":"test","name":"Test","url":"https://radio.example/stream","metadata_url":"https://radio.example/status-json.xsl","metadata_source":"ICECAST_JSON"}]}"""
        )
        assertEquals("https://radio.example/status-json.xsl", stations.single().metadataUrl)
        assertEquals(MetadataSource.ICECAST_JSON, stations.single().metadataSource)
    }

    @Test fun oldStationPackWithoutMetadataFieldsRemainsValid() {
        val stations = RadioStationStore.parseJson(
            """{"format":"ivan-radio-stations","version":1,"stations":[{"id":"old","name":"Old","url":"https://radio.example/stream"}]}"""
        )
        assertEquals(null, stations.single().metadataUrl)
        assertEquals(MetadataSource.ICECAST_JSON, stations.single().metadataSource)
    }

    @Test fun metadataRedirectAllowsRelativeHttpsLocation() {
        assertEquals(
            "https://status.example/api/nowplaying",
            resolveRadioMetadataRedirect("https://status.example/api/status", "/api/nowplaying")
        )
    }

    @Test fun metadataRedirectRejectsHttpDowngrade() {
        assertEquals(null, resolveRadioMetadataRedirect("https://status.example/status", "http://status.example/nowplaying"))
    }

    @Test fun metadataRedirectRejectsEmbeddedCredentials() {
        assertEquals(null, resolveRadioMetadataRedirect("https://status.example/status", "https://user:pass@status.example/nowplaying"))
    }

    @Test fun parsesShoutcastJsonStatus() {
        val result = RadioJsonParser.parse(
            """{"songtitle":"Artist - Live Song","artist":"Artist"}""",
            "Radio",
            MetadataSource.SHOUTCAST_JSON
        )
        assertEquals(MetadataSource.SHOUTCAST_JSON, result.source)
        assertEquals("Artist", result.artist)
        assertEquals("Live Song", result.title)
    }

    @Test fun parsesRadioParadiseNowPlayingPayload() {
        val result = RadioJsonParser.parse(
            """{"time":190,"artist":"Widowspeak","title":"No Driver","album":"Roses","year":"2026"}""",
            "Radio Paradise",
            MetadataSource.ICECAST_JSON
        )
        assertEquals("Widowspeak", result.artist)
        assertEquals("No Driver", result.title)
        assertTrue(result.hasTrack)
    }

    @Test fun resolvesSomaFmGrooveSaladNowPlayingEndpoint() {
        assertEquals(
            "https://somafm.com/songs/groovesalad.json",
            RadioMetadataDefaults.metadataUrl("https://ice.somafm.com/groovesalad")
        )
        assertEquals(
            "https://somafm.com/songs/groovesalad.json",
            RadioMetadataDefaults.metadataUrl("https://ice5.somafm.com/groovesalad-128-mp3")
        )
    }

    @Test fun resolvesSomaFmIndiePopNowPlayingEndpoint() {
        assertEquals(
            "https://somafm.com/songs/indiepop.json",
            RadioMetadataDefaults.metadataUrl("https://ice.somafm.com/indiepop")
        )
        assertEquals(
            "https://somafm.com/songs/indiepop.json",
            RadioMetadataDefaults.metadataUrl("https://ice5.somafm.com/indiepop-128-aac")
        )
    }

    @Test fun doesNotGuessMetadataEndpointForUnknownSomaFmChannel() {
        assertEquals(null, RadioMetadataDefaults.metadataUrl("https://ice.somafm.com/unknown"))
        assertEquals(null, RadioMetadataDefaults.metadataUrl("https://radio.example/groovesalad"))
    }

    @Test fun parsesSomaFmSongsArrayUsingCurrentSongAtIndexZero() {
        val result = RadioJsonParser.parse(
            """{"id":"groovesalad","songs":[{"title":"Space Travels","artist":"Lukas Midub & Thomas Lemmer","album":"Shiny Lights"},{"title":"Old Song","artist":"Old Artist"}]}""",
            "SomaFM Groove Salad",
            MetadataSource.ICECAST_JSON
        )
        assertEquals("Lukas Midub & Thomas Lemmer", result.artist)
        assertEquals("Space Travels", result.title)
    }

    @Test fun resolvesOnlyTheVerifiedRadioParadiseMainMixEndpoint() {
        assertEquals(
            "https://api.radioparadise.com/api/now_playing?chan=0",
            RadioMetadataDefaults.metadataUrl("https://stream.radioparadise.com/mp3-128")
        )
        assertEquals(null, RadioMetadataDefaults.metadataUrl("https://ice.somafm.com/groovesalad"))
        assertEquals(null, RadioMetadataDefaults.metadataUrl("https://stream.radioparadise.com/unknown"))
    }

    @Test fun parsesNestedIcecastJson() {
        val result = RadioJsonParser.parse("""{"icestats":{"source":{"title":"Artist - Song","artist":"Artist"}}}""", "Radio", MetadataSource.ICECAST_JSON)
        assertTrue(result.hasTrack); assertEquals("Artist", result.artist); assertEquals("Song", result.title)
    }

    @Test fun parsesExplicitHttpsTrackDownloadUrlFromStationJson() {
        val result = RadioJsonParser.parse(
            """{"artist":"Artist","title":"Song","download_url":"https://cdn.example/song.mp3"}""",
            "Radio",
            MetadataSource.ICECAST_JSON
        )
        assertEquals("https://cdn.example/song.mp3", result.downloadUrl)
    }

    @Test fun rejectsNonHttpsTrackDownloadUrlFromStationJson() {
        val result = RadioJsonParser.parse(
            """{"artist":"Artist","title":"Song","download_url":"http://cdn.example/song.mp3"}""",
            "Radio",
            MetadataSource.ICECAST_JSON
        )
        assertEquals(null, result.downloadUrl)
    }


    @Test fun rejectsTrackDownloadUrlWithEmbeddedCredentials() {
        val result = RadioJsonParser.parse(
            """{"artist":"Artist","title":"Song","download_url":"https://user:pass@cdn.example/song.mp3"}""",
            "Radio",
            MetadataSource.ICECAST_JSON
        )
        assertEquals(null, result.downloadUrl)
    }

    @Test fun acceptsExplicitFileUrlFromStationJson() {
        val result = RadioJsonParser.parse(
            """{"artist":"Artist","title":"Song","file_url":"https://cdn.example/song.flac"}""",
            "Radio",
            MetadataSource.ICECAST_JSON
        )
        assertEquals("https://cdn.example/song.flac", result.downloadUrl)
    }

    @Test fun rejectsDownloadUrlFromDifferentNestedTrackRecord() {
        val result = RadioJsonParser.parse(
            """{"artist":"Current Artist","title":"Current Song","history":[{"artist":"Old Artist","title":"Old Song","download_url":"https://cdn.example/old.mp3"}]}""",
            "Radio",
            MetadataSource.ICECAST_JSON
        )
        assertEquals("Current Artist", result.artist)
        assertEquals("Current Song", result.title)
        assertEquals(null, result.downloadUrl)
    }

    @Test fun acceptsDownloadUrlBesideMatchingNestedTrackMetadata() {
        val result = RadioJsonParser.parse(
            """{"icestats":{"source":{"artist":"Artist","title":"Song","download_url":"https://cdn.example/song.mp3"}}}""",
            "Radio",
            MetadataSource.ICECAST_JSON
        )
        assertEquals("Artist", result.artist)
        assertEquals("Song", result.title)
        assertEquals("https://cdn.example/song.mp3", result.downloadUrl)
    }

    @Test fun ignoresAmbiguousHttpsAudioUrlThatMayBeTheLiveStream() {
        val result = RadioJsonParser.parse(
            """{"artist":"Artist","title":"Song","audio_url":"https://radio.example/live.mp3"}""",
            "Radio",
            MetadataSource.ICECAST_JSON
        )
        assertEquals(null, result.downloadUrl)
    }

    @Test fun acceptsExplicitTrackUrlFromStationJson() {
        val result = RadioJsonParser.parse(
            """{"artist":"Artist","title":"Song","track_url":"https://cdn.example/song.mp3"}""",
            "Radio",
            MetadataSource.ICECAST_JSON
        )
        assertEquals("https://cdn.example/song.mp3", result.downloadUrl)
    }

    @Test fun trackDownloadUrlIsClearedWhenTrackIsCleared() {
        RadioPlaybackState.clearTrack()
        RadioPlaybackState.publishTrack("Artist", "Song", "https://cdn.example/song.mp3")
        assertEquals("https://cdn.example/song.mp3", RadioPlaybackState.current().downloadUrl)
        RadioPlaybackState.clearTrack()
        assertEquals(null, RadioPlaybackState.current().downloadUrl)
    }
 
    @Test fun icyRefreshPreservesJsonDownloadUrlForSameTrack() {
        RadioPlaybackState.clearTrack()
        RadioPlaybackState.publishTrack("Artist", "Song", "https://cdn.example/song.mp3", MetadataSource.ICECAST_JSON)
        RadioPlaybackState.publishTrack("Artist", "Song", null, MetadataSource.ICY)
        assertEquals("https://cdn.example/song.mp3", RadioPlaybackState.current().downloadUrl)
    }

    @Test fun icyNewTrackClearsPreviousJsonDownloadUrl() {
        RadioPlaybackState.clearTrack()
        RadioPlaybackState.publishTrack("Artist", "Old Song", "https://cdn.example/old.mp3", MetadataSource.ICECAST_JSON)
        RadioPlaybackState.publishTrack("Artist", "New Song", null, MetadataSource.ICY)
        assertEquals(null, RadioPlaybackState.current().downloadUrl)
    }

    @Test fun jsonTrackWithoutDownloadUrlClearsPreviousFileUrl() {
        RadioPlaybackState.clearTrack()
        RadioPlaybackState.publishTrack("Artist", "Old Song", "https://cdn.example/old.mp3", MetadataSource.ICECAST_JSON)
        RadioPlaybackState.publishTrack("Artist", "New Song", null, MetadataSource.ICECAST_JSON)
        assertEquals(null, RadioPlaybackState.current().downloadUrl)
    }

    @Test fun icyMetadataCannotContainTrackDownloadUrl() {
        val result = RadioTrackParser.parseIcyBlock("Radio", "StreamTitle='Artist - Song';")
        assertEquals(MetadataSource.ICY, result.source)
        assertEquals(null, result.downloadUrl)
    }
}
