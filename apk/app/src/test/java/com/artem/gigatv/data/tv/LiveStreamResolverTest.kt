package com.artem.gigatv.data.tv

import com.artem.gigatv.APP_USER_AGENT
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class LiveStreamResolverTest {
    private val channel = liveChannels.single { it.smotrimId == 1 }
    private val smotrimUrl = "https://live.smotrim.ru/vgtrk/0/russia1-hd/index.m3u8"
    private val rutubeUrl = "https://bl.rutube.ru/live/index.m3u8?test=1"
    private val smotrim = """{
        "status":"OK","notice":null,"auth":{"code":0},
        "data":{"id":1,"isEnabledToEmbed":true,"streams":{"m3u8":"$smotrimUrl"}}
    }"""
    private val rutube = """{
        "video_id":"${channel.id}","stream_type":"broadcast","has_video":true,
        "acl_access":{"allowed":true},"drm_token":null,"limits":[],
        "live_streams":{"hls":[
            {"is_video":false,"is_audio":true,"url":"https://bl.rutube.ru/audio.m3u8"},
            {"is_video":true,"is_audio":true,"url":"$rutubeUrl"}
        ]}
    }"""

    private val requests = mutableListOf<Request>()
    private var json = ""
    private var status = 200
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        requests.add(chain.request())
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .message("test").code(status).body(Buffer().writeUtf8(json).asResponseBody()).build()
    }.build()

    private fun resolve(body: String, source: LiveSource = LiveSource.RUTUBE) = runBlocking {
        json = body
        LiveStreamResolver.resolve(channel, source, client)
    }

    @Test fun refreshesSmotrimPlaylistForEveryOpen() {
        assertEquals(smotrimUrl, resolve(smotrim, LiveSource.SMOTRIM))
        val next = "$smotrimUrl?test=2"
        assertEquals(next, resolve(smotrim.replace(smotrimUrl, next), LiveSource.SMOTRIM))
        assertEquals(2, requests.size)
        with(requests.first()) {
            assertEquals("https://player-api.smotrim.ru/api/v1/channel/1", url.toString())
            assertEquals(APP_USER_AGENT, header("User-Agent"))
            assertTrue(cacheControl.noCache && cacheControl.noStore)
        }
    }

    @Test fun checksPermissionsAndIdentityBeforeUsingSmotrimPlaylist() {
        for (denied in listOf(
            smotrim.replace("OK", "ERROR"), smotrim.replace("null", "{}"),
            smotrim.replace(":0", ":1"), smotrim.replace("true", "false")
        )) assertThrows(LiveAccessDenied::class.java) { resolve(denied, LiveSource.SMOTRIM) }
        assertThrows(IOException::class.java) { resolve(smotrim.replace(":1,", ":3,"), LiveSource.SMOTRIM) }
    }

    @Test fun declaresEmbeddingContextAndSkipsAudioOnlyStreams() {
        assertEquals(rutubeUrl, resolve(rutube))
        assertEquals("https://rutube.ru/api/play/options/${channel.id}/" +
            "?referer=https%3A%2F%2Fappassets.androidplatform.net%2F", requests.single().url.toString())
    }

    @Test fun treatsAccessLimitsAndRestrictedStatusesAsDenials() {
        for (denied in listOf(
            rutube.replace("\"allowed\":true", "\"allowed\":false"),
            rutube.replace("null", "\"restricted\""), rutube.replace("[]", "[1]")
        )) assertThrows(LiveAccessDenied::class.java) { resolve(denied) }
        for (code in listOf(401, 403, 404, 451)) {
            status = code
            assertThrows(LiveAccessDenied::class.java) { resolve(rutube) }
        }
    }

    @Test fun rejectsWrongChannelMissingTracksUnsafeUrlsAndOversizedUnknownLength() {
        for (invalid in listOf(
            rutube.replace(channel.id, "0".repeat(32)),
            rutube.replace("broadcast", "vod"), rutube.replace("\"has_video\":true", "\"has_video\":false"),
            rutube.replace("\"is_video\":true", "\"is_video\":false"),
            rutube.replace("\"is_audio\":true", "\"is_audio\":false"),
            rutube.replace(rutubeUrl, "https://bl.rutube.ru.invalid/stream.m3u8"),
            rutube.replace(rutubeUrl, "https://bl.rutube.ru/page.html"),
            rutube + " ".repeat(1024 * 1024), "not json"
        )) assertFalse(assertThrows(IOException::class.java) { resolve(invalid) } is LiveAccessDenied)
    }

    @Test fun ctcNeverRequestsRutubeOrTreatsTheWebsiteAsAnHlsPlaylist() {
        val ctc = liveChannels.single { it.id == "ctc" }
        for (source in LiveSource.entries) {
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { LiveStreamResolver.resolve(ctc, source, client) }
            }
        }
        assertTrue(requests.isEmpty())
    }

    @Test fun ntvUsesItsOwnPlaylistAndRejectsUnlistedSources() {
        val ntv = liveChannels.single { it.name == "НТВ" }
        assertEquals("https://cdn.ntv.ru/ntv0_hd/index.m3u8", runBlocking {
            LiveStreamResolver.resolve(ntv, LiveSource.NTV, client)
        })
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { LiveStreamResolver.resolve(ntv, LiveSource.RUTUBE, client) }
        }
        assertTrue(requests.isEmpty())
    }
}
