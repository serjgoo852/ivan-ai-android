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
    @Test fun decodesDecimalAndHexHtmlEntitiesBeforeSplittingTrack() {
        val result = RadioTrackParser.parse("Radio", "&#1044;&#x43E;&#x431;&#x440;&#x44B;&#x439; - &#1052;&#x438;&#x440;")
        assertEquals("Добрый", result.artist)
        assertEquals("Мир", result.title)
        assertEquals("Добрый — Мир", result.trackLabel)
        assertEquals("Добрый - Мир", result.searchQuery)
    }

    @Test fun decodesNamedHtmlEntitiesInTrackMetadata() {
        val result = RadioTrackParser.parse("Radio", "AC&amp;DC - Rock &quot;n&quot; Roll")
        assertEquals("AC&DC", result.artist)
        assertEquals("Rock \"n\" Roll", result.title)
        assertEquals("AC&DC — Rock \"n\" Roll", result.trackLabel)
        assertEquals("AC&DC - Rock \"n\" Roll", result.searchQuery)
    }

    @Test fun decodesMixedHtmlEntitiesWithoutChangingUnknownEntities() {
        val result = RadioTrackParser.parse("Radio", "A&amp;B &#x43; &#67; - C&nbsp;D &unknown;")
        assertEquals("A&B C C", result.artist)
        assertEquals("C D &unknown;", result.title)
        assertEquals("A&B C C — C D &unknown;", result.trackLabel)
        assertEquals("A&B C C - C D &unknown;", result.searchQuery)
    }

    @Test fun decodesHtmlEntitiesInJsonArtistAndTitle() {
        val result = RadioJsonParser.parse(
            """{"artist":"A&amp;B","title":"A&amp;B - &#x41; Song &quot;Live&quot;"}""",
            "Radio",
            MetadataSource.ICECAST_JSON
        )
        assertEquals("A&B", result.artist)
        assertEquals("A - Song \"Live\"", result.title)
        assertEquals("A&B — A - Song \"Live\"", result.trackLabel)
        assertEquals("A&B - A - Song \"Live\"", result.searchQuery)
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
}
