package com.example

import com.example.data.model.VideoQuality
import com.example.data.remote.StremioManifestParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StremioManifestParserTest {

    private val parser = StremioManifestParser()

    @Test
    fun normalizeManifestUrl_handlesStremioSchemeAndMissingSuffix() {
        assertEquals(
            "https://addon.example.com/config/manifest.json",
            parser.normalizeManifestUrl("stremio://addon.example.com/config/manifest.json")
        )
        assertEquals(
            "https://addon.example.com/manifest.json",
            parser.normalizeManifestUrl("https://addon.example.com")
        )
        assertEquals(
            "https://iptv.example.com/live.m3u8",
            parser.normalizeManifestUrl("https://iptv.example.com/live.m3u8")
        )
    }

    @Test
    fun qualityDetection_identifies4kFhdHdAndSd() {
        assertEquals(VideoQuality.UHD_4K, VideoQuality.detect("Sports Arena 4K UHD"))
        assertEquals(VideoQuality.FHD, VideoQuality.detect("World News 1080p FHD"))
        assertEquals(VideoQuality.HD, VideoQuality.detect("Cinema Plus HD"))
        assertEquals(VideoQuality.SD, VideoQuality.detect("Classic Retro SD 480p"))
    }

    @Test
    fun m3uPlaylistParser_extractsChannelsAndMetadata() {
        val sampleM3u = """
            #EXTM3U url-tvg="https://epg.example.com/guide.xml"
            #EXTINF:-1 tvg-id="news.uk" tvg-logo="https://logo.example/news.png" group-title="News" tvg-language="English",Global News FHD
            https://stream.example.com/news.m3u8
            #EXTINF:-1 tvg-id="sport.es" group-title="Sports" tvg-language="Spanish",Deportes Arena 4K
            https://stream.example.com/sports.m3u8
        """.trimIndent()

        val bundle = parser.parseM3uPlaylist(
            playlistUrl = "https://iptv.example.com/channels.m3u",
            m3uContent = sampleM3u,
            optionalEpgUrl = null,
            existingFavorites = emptySet(),
            startingChannelNumber = 101
        )

        assertEquals(2, bundle.channels.size)
        assertEquals("https://epg.example.com/guide.xml", bundle.addon.epgUrl)
        assertEquals("FHD", bundle.channels[0].quality)
        assertEquals("News", bundle.channels[0].category)
        assertEquals("English", bundle.channels[0].language)
        assertEquals("UHD_4K", bundle.channels[1].quality)
        assertEquals("Spanish", bundle.channels[1].language)
        assertTrue(bundle.programs.isNotEmpty())
    }

    @Test
    fun builtInShowcaseAddon_providesPopulatedChannelsAndEpg() {
        val showcase = parser.buildOpenBroadcastShowcaseAddon()
        assertTrue(showcase.channels.size >= 8)
        assertTrue(showcase.programs.size >= showcase.channels.size * 5)
        assertTrue(showcase.channels.any { it.quality == VideoQuality.UHD_4K.name })
        assertTrue(showcase.channels.any { it.quality == VideoQuality.SD.name })
    }
}
