package com.artem.gigatv.data.tv

import java.net.URI
import org.junit.Assert.*
import org.junit.Test

class TvChannelsTest {
    @Test fun eachChannelHasAUniqueNameAndAnHttpsPage() {
        assertEquals(liveChannels.size, liveChannels.distinctBy { it.name }.size)
        assertEquals(liveChannels.size, liveChannels.distinctBy { it.id }.size)
        assertTrue(liveChannels.any { it.name == "Россия 1" })
        assertTrue(liveChannels.any { it.name == "НТВ" })
        for (channel in liveChannels) {
            for (url in listOfNotNull(channel.pageUrl, channel.logoUrl)) {
                val uri = URI(url)
                assertEquals("https", uri.scheme)
                assertNotNull(uri.host)
                assertNull(uri.userInfo)
            }
        }
    }

    @Test fun switchingGoesBothWaysThroughExactlyTheChannelsInTheGrid() {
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

    @Test fun ctcUsesOnlyTheBroadcastersPageInTheSameChannelList() {
        val ctc = liveChannels.single { it.name == "СТС" }
        assertEquals("ctc", ctc.id)
        assertEquals("https://ctc.ru/online/", ctc.pageUrl)
        assertEquals(listOf(LiveSource.CTC), ctc.sources)
        assertTrue(LiveSource.CTC.acceptsUrl(ctc.pageUrl))
        assertThrows(IllegalArgumentException::class.java) { ctc.copy(website = null) }
        assertThrows(IllegalArgumentException::class.java) { ctc.copy(website = "https://example.org/") }
        assertThrows(IllegalArgumentException::class.java) {
            ctc.copy(sources = listOf(LiveSource.CTC, LiveSource.RUTUBE))
        }
        for (url in listOf("https://ctc.ru/", "https://ctc.ru.evil.org/online/",
            "https://ctc.ru@other.org/online/", "http://ctc.ru/online/", "https://ctc.ru:444/online/",
            "file:///online/", "https://ctc.ru/online/?next=example.org")) {
            assertFalse(url, LiveSource.CTC.acceptsUrl(url))
        }
    }

    @Test fun onlyValidIdsCanBeUsedForChannelNavigation() {
        val original = liveChannels.first()
        for (bad in listOf("", "ctc", "https://example.org", "abc", "';alert(1)//", "0".repeat(33))) {
            assertThrows(IllegalArgumentException::class.java) { original.copy(id = bad) }
        }
    }

    @Test fun aWebsiteAloneCannotCreateAChannelTile() {
        val original = liveChannels.first()
        assertNotNull(original.website)
        assertThrows(IllegalArgumentException::class.java) {
            original.copy(sources = emptyList(), smotrimId = null)
        }
    }
}
