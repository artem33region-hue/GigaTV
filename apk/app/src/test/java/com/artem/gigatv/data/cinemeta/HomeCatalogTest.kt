package com.artem.gigatv.data.cinemeta

import com.artem.gigatv.data.catalog.CatalogMovie
import com.artem.gigatv.data.catalog.CatalogRows
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test

class HomeCatalogTest {
    private fun withCatalog(response: (String) -> MockResponse, test: (CinemetaRepository) -> Unit) {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = response(request.path!!.substringBefore('?'))
            }
            server.start()
            test(CinemetaRepository(baseUrl = server.url("/").toString(), reportFailure = { _, _ -> }))
        }
    }

    @Test fun successfulRowsArriveProgressivelyInCatalogOrderDespiteOneFailure() {
        withCatalog({ path ->
            when (path) {
                "/catalog/movie/top.json" -> MockResponse().setBody(
                    """{"metas":[{"id":"tt0000001","name":"Film","type":"movie"}]}"""
                )
                "/catalog/series/top.json" -> MockResponse().setBody(
                    """{"metas":[{"id":"tt0000002","name":"Show","type":"series"}]}"""
                )
                else -> MockResponse().setResponseCode(403)
            }
        }) { repository ->
            val snapshots = CopyOnWriteArrayList<CatalogRows>()
            val rows = runBlocking { repository.homeRows { snapshots.add(it) } }
            assertEquals(listOf(1, 2), snapshots.map { it.size })
            assertEquals(rows, snapshots.last())
            assertEquals(listOf("Film", "Show"), rows.map { it.second.single().title })
            assertTrue(rows.last().second.single().isSeries)
        }
    }

    @Test fun partialRefreshReplacesOneRowAndKeepsOnlyCachedRowsFromThisSource() {
        val cached = listOf(
            "Популярные фильмы" to listOf(CatalogMovie(1, "cinemeta", "Old")),
            "Популярные сериалы" to listOf(CatalogMovie(2, "cinemeta", "Show", isSeries = true)),
            "Высокий рейтинг IMDb" to listOf(CatalogMovie(3, "tmdb", "Other"))
        )
        withCatalog({ path ->
            if (path == "/catalog/movie/top.json") MockResponse().setBody(
                """{"metas":[{"id":"tt0000004","name":"New"}]}"""
            ) else MockResponse().setResponseCode(503)
        }) { repository ->
            val rows = runBlocking { repository.homeRows(cached) }
            assertEquals(listOf("New", "Show"), rows.map { it.second.single().title })
        }
    }

    @Test fun unreachableRedirectorFallsBackToTheThreeOfficialCatalogPaths() {
        val requests = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests.add(request.url.toString())
            if (request.url.host == "v3-cinemeta.strem.io") throw UnknownHostException()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"metas":[{"id":"tt0000001","name":"Film"}]}""".toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        val rows = runBlocking { CinemetaRepository(suppliedClient = client).homeRows() }
        assertEquals(3, rows.size)
        assertEquals(6, requests.size)
        assertTrue(requests.containsAll(listOf(
            "https://cinemeta-catalogs.strem.io/top/catalog/movie/top.json",
            "https://cinemeta-catalogs.strem.io/top/catalog/series/top.json",
            "https://cinemeta-catalogs.strem.io/imdbRating/catalog/movie/imdbRating.json"
        )))
    }

    @Test fun accessDeniedAndTlsFailuresDoNotTriggerFallback() {
        for (failure in listOf(CinemetaHttpFailure(403), SSLHandshakeException("certificate"))) {
            val hosts = CopyOnWriteArrayList<String>()
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                hosts.add(chain.request().url.host)
                throw failure
            }.build()
            assertThrows(failure.javaClass) {
                runBlocking { CinemetaRepository(suppliedClient = client).homeRows() }
            }
            assertEquals(List(3) { "v3-cinemeta.strem.io" }, hosts)
        }
    }

    @Test fun emptyMovieMetadataCannotReplaceTheSelectedFilm() {
        withCatalog({ MockResponse().setBody("""{"meta":{}}""") }) { repository ->
            assertNull(runBlocking { repository.details(1, series = false) })
        }
    }

    @Test fun invalidItemsAndDuplicateIdsDoNotDiscardGoodMovies() {
        withCatalog({ MockResponse().setBody(
            """{"metas":[
                {"id":"tt0000001","name":"First"},
                {"id":"tt0000002","name":"Broken","genres":{}},
                {"id":"tt0000000","name":"Zero"},
                {"id":"tt0000003","name":"  "},
                {"id":"tt0000001","name":"First"},
                {"id":"tt0000004","name":"Last"}
            ]}"""
        ) }) { repository ->
            val rows = runBlocking { repository.homeRows() }
            assertTrue(rows.isNotEmpty())
            rows.forEach { (_, movies) -> assertEquals(listOf(1, 4), movies.map { it.id }) }
        }
    }

    @Test fun accessDeniedIsReportedWithTheHttpStatus() {
        withCatalog({ MockResponse().setResponseCode(403) }) { repository ->
            val error = assertThrows(IOException::class.java) { runBlocking { repository.homeRows() } }
            assertTrue(error.message.orEmpty().contains("403"))
        }
    }

    @Test fun allRowsEmptyIsAnExplicitFailure() {
        withCatalog({ MockResponse().setBody("""{"metas":[]}""") }) { repository ->
            assertThrows(IOException::class.java) { runBlocking { repository.homeRows() } }
        }
    }

    @Test fun missingMetasAndUnusableItemsAreSchemaErrors() {
        for (body in listOf("{}", """{"metas":[{"id":"tt0000000","name":"Invalid"}]}""")) {
            withCatalog({ MockResponse().setBody(body) }) { repository ->
                assertThrows(SerializationException::class.java) { runBlocking { repository.homeRows() } }
            }
        }
    }

    @Test fun cancellationFromTheCollectorIsNotTreatedAsARowFailure() {
        withCatalog({ MockResponse().setBody("""{"metas":[{"id":"tt0000001","name":"Film"}]}""") }) { repository ->
            assertThrows(CancellationException::class.java) {
                runBlocking { repository.homeRows { throw CancellationException("Screen closed") } }
            }
        }
    }
}
