package com.artem.gigatv.data.jacred

import com.artem.gigatv.APP_USER_AGENT
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JacredRepositoryTest {
    @get:Rule val temp = TemporaryFolder()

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
            val movie = repository.search("Film & sequel", "2025", false).releases.single()
            assertEquals(2160, movie.quality)
            assertEquals(listOf("Studio"), movie.voices)
            assertEquals(40, movie.sid)
            assertEquals("1 GB", movie.sizeName)
            val request = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertEquals(APP_USER_AGENT, request.getHeader("User-Agent"))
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
            assertEquals("Film", repository.search("Film", "", false).releases.single().title)
            val empty = repository.search("Other", "", false)
            assertNull(empty.error)
            assertTrue(empty.releases.isEmpty())
            assertTrue(server.takeRequest(1, TimeUnit.SECONDS)!!.path!!.startsWith("/api/v2.0/"))
            repeat(2) {
                val request = server.takeRequest(1, TimeUnit.SECONDS)!!
                assertTrue(request.path!!.startsWith("/api/v1.0/torrents?"))
                assertEquals(APP_USER_AGENT, request.getHeader("User-Agent"))
            }
        }
    }

    @Test fun doesNotSendFallbackRequestsWhenRateLimited() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(429))
            val repository = JacredRepository(flowOf(server.url("/").toString()))
            assertNotNull(repository.search("Film", "", false).error)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun htmlAndMissingResultsAreErrorsRatherThanEmptyResults() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val repository = JacredRepository(flowOf(server.url("/").toString()))
            for (body in listOf("<html>offline</html>", "{}")) {
                server.enqueue(MockResponse().setBody(body))
                assertNotNull(repository.search("Film", "", false).error)
            }
        }
    }

    @Test fun returnAfterRestartUsesLastListAndRefreshPreservesItUntilNewResultsArrive() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            fun repo() = JacredRepository(flowOf(server.url("/").toString()), cacheDirectory = temp.root)
            fun film(title: String) = MockResponse().setBody(
                """{"Results":[{"Title":"$title","MagnetUri":"magnet:?xt=test"}]}"""
            )
            server.enqueue(film("First"))
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(MockResponse().setBody("""{"Results":[]}"""))
            server.enqueue(film("New"))
            assertEquals("First", repo().search("Film", "2005", false).releases.single().title)
            val restored = repo().search(" Film ", "2005", false, preferSaved = true)
            assertTrue(restored.saved)
            assertNull(restored.error)
            assertEquals("First", restored.releases.single().title)
            assertEquals(1, server.requestCount)
            val denied = repo().search("Film", "2005", false)
            assertTrue(denied.error.orEmpty().contains("403"))
            assertEquals(restored.releases, denied.releases)
            assertEquals(2, server.requestCount)
            assertEquals(restored, repo().search("Film", "2005", false))
            val refreshed = repo().search("Film", "2005", false)
            assertFalse(refreshed.saved)
            assertEquals("New", refreshed.releases.single().title)
            assertEquals(refreshed.releases, repo().search("Film", "2005", false, preferSaved = true).releases)
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun oldHistoryWithoutSavedResultsMakesOnlyOneRequestAndReportsAccessErrors() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val repo = JacredRepository(flowOf(server.url("/").toString()), cacheDirectory = temp.root)
            for (code in listOf(401, 403)) {
                server.enqueue(MockResponse().setResponseCode(code))
                val result = repo.search("Film", "2005", false, preferSaved = true)
                assertFalse(result.saved)
                assertTrue(result.releases.isEmpty())
                assertTrue(result.error.orEmpty().contains("HTTP $code"))
            }
            assertEquals(2, server.requestCount)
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
