package com.artem.gigatv.data.jacred

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class JacredRepositoryTest {
    @Test fun mapsJackettMetadataAndFiltersYearCategoryAndDuplicates() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"Results":[
                {"Title":"Film / 2025 / 2160p","MagnetUri":"magnet:?xt=urn:btih:a","Tracker":"tracker","Size":1000,"Seeders":40,"Peers":2,
                 "info":{"quality":2160,"voices":["Studio"],"types":["movie"],"relased":2025,"sizeName":"1 GB"}},
                {"Title":"Duplicate","MagnetUri":"magnet:?xt=urn:btih:a","Category":2000},
                {"Title":"TV","MagnetUri":"magnet:?xt=urn:btih:b","Category":[5000]},
                {"Title":"Old film","MagnetUri":"magnet:?xt=urn:btih:c","info":{"relased":2024}}
            ]}"""))
            val repository = JacredRepository(flowOf(server.url("/").toString()))
            val movie = repository.search("Film & sequel", "2025", false).getOrThrow().single()
            assertEquals(2160, movie.quality)
            assertEquals(listOf("Studio"), movie.voices)
            assertEquals(40, movie.sid)
            assertEquals("1 GB", movie.sizeName)
            val request = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertEquals("/api/v2.0/indexers/all/results", request.requestUrl!!.encodedPath)
            assertEquals("Film & sequel", request.requestUrl!!.queryParameter("Query"))
        }
    }

    @Test fun fallsBackToNativeApiAndRemembersWorkingEndpoint() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setBody("""[{"title":"Film","magnet":"magnet:?xt=test","types":["movie"]}]"""))
            server.enqueue(MockResponse().setBody("[]"))
            val repository = JacredRepository(flowOf(server.url("/").toString()))
            assertEquals("Film", repository.search("Film", "", false).getOrThrow().single().title)
            assertTrue(repository.search("Other", "", false).getOrThrow().isEmpty())
            assertTrue(server.takeRequest(1, TimeUnit.SECONDS)!!.path!!.startsWith("/api/v2.0/"))
            repeat(2) { assertTrue(server.takeRequest(1, TimeUnit.SECONDS)!!.path!!.startsWith("/api/v1.0/torrents?")) }
        }
    }

    @Test fun doesNotSendFallbackRequestsWhenRateLimited() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(429))
            val repository = JacredRepository(flowOf(server.url("/").toString()))
            assertTrue(repository.search("Film", "", false).isFailure)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun htmlAndMissingResultsAreErrorsRatherThanEmptyResults() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val repository = JacredRepository(flowOf(server.url("/").toString()))
            for (body in listOf("<html>offline</html>", "{}")) {
                server.enqueue(MockResponse().setBody(body))
                assertTrue(repository.search("Film", "", false).isFailure)
            }
        }
    }

    @Test fun cancellationInterruptsTheResponseBody() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"Results":[]}""").setBodyDelay(2, TimeUnit.SECONDS))
            val repository = JacredRepository(flowOf(server.url("/").toString()))
            val job = async(Dispatchers.Default) { repository.search("Film", "", false) }
            assertNotNull(server.takeRequest(1, TimeUnit.SECONDS))
            job.cancelAndJoin()
            assertTrue(job.isCancelled)
        }
    }
}
