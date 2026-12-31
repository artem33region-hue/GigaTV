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
        assertFalse(seen.any { it.rutubeId == null })
    }

    @Test fun onlyVideoIdsCanBeUsedInTheEmbeddedPlayer() {
        val original = liveChannels.first()
        for (bad in listOf("", "https://example.org", "abc", "';alert(1)//", "0".repeat(33))) {
            assertThrows(IllegalArgumentException::class.java) { original.copy(rutubeId = bad) }
        }
        assertThrows(IllegalArgumentException::class.java) { original.copy(rutubeId = null, website = null) }
    }
}
