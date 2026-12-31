package com.artem.gigatv.data.tv

import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class TvChannelsTest {
    @Test fun eachChannelHasAUniqueNameAndAnHttpsPage() {
        assertEquals(tvChannels.size, tvChannels.distinctBy { it.name }.size)
        assertEquals(liveChannels.size, liveChannels.distinctBy { it.rutubeId }.size)
        assertTrue(liveChannels.any { it.name == "Россия 1" })
        assertTrue(liveChannels.any { it.name == "НТВ" })
        for (channel in tvChannels) {
            for (url in listOf(channel.pageUrl, channel.logoUrl)) {
                val uri = URI(url)
                assertEquals("https", uri.scheme)
                assertNotNull(uri.host)
                assertNull(uri.userInfo)
            }
        }
    }

    @Test fun switchingGoesBothWaysAndSkipsChannelsRequiringABrowser() {
        assertEquals(liveChannels.first(), adjacentChannel(liveChannels.last(), 1))
        assertEquals(liveChannels.last(), adjacentChannel(liveChannels.first(), -1))
        val seen = mutableSetOf<TvChannel>()
        var channel = liveChannels.first()
        repeat(liveChannels.size) {
            assertTrue(seen.add(channel))
            val next = adjacentChannel(channel, 1)
            assertEquals(channel, adjacentChannel(next, -1))
            channel = next
        }
        assertEquals(liveChannels.toSet(), seen)
        assertTrue(seen.all { it.sources.isNotEmpty() })
        assertTrue(externalChannels.none { it in seen })
        assertEquals(tvChannels.toSet(), seen + externalChannels)
        assertTrue(externalChannels.map { it.name }.containsAll(listOf("Первый канал", "Матч ТВ")))
        assertEquals(listOf(LiveSource.NTV), seen.single { it.name == "НТВ" }.sources)
        assertEquals(setOf(1, 3, 4), seen.mapNotNull { it.smotrimId }.toSet())
        assertTrue(seen.all { it.sources.distinct() == it.sources })
    }

    @Test fun streamAndSegmentAddressesStayOnTheExpectedHttpsHosts() {
        assertTrue(LiveSource.RUTUBE.acceptsUrl("https://s1.rtbcdn.ru/path/123.ts?x=1"))
        assertTrue(LiveSource.RUTUBE.acceptsUrl("https://river-1.rutube.ru/live/playlist.m3u8"))
        for (uri in listOf(
            "http://bl.rutube.ru/live", "https://bl.rutube.ru:4443/live",
            "https://evilrutube.ru/live", "https://rtbcdn.ru.example.com/live",
            "https://a:b@bl.rutube.ru/path", "https://127.0.0.1/live", "file:///etc/passwd"
        )) assertFalse(uri, LiveSource.RUTUBE.acceptsUrl(uri))
        assertFalse(LiveSource.NTV.acceptsUrl("https://bl.rutube.ru/live"))
        assertFalse(LiveSource.SMOTRIM.acceptsUrl("https://cdn.ntv.ru/live"))
    }

    @Test fun onlyValidVideoIdsCanBeUsedForChannelNavigation() {
        val original = liveChannels.first()
        for (bad in listOf("", "https://example.org", "abc", "';alert(1)//", "0".repeat(33))) {
            assertThrows(IllegalArgumentException::class.java) { original.copy(rutubeId = bad) }
        }
        assertThrows(IllegalArgumentException::class.java) { original.copy(rutubeId = null, website = null) }
    }
}
