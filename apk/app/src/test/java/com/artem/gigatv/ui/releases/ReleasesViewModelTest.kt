package com.artem.gigatv.ui.releases

import com.artem.gigatv.data.jacred.JacredRepository
import com.artem.gigatv.ui.details.TorrentSearchSpec
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class ReleasesViewModelTest {
    private val spec = TorrentSearchSpec("Film", "2005", false, null)

    @Test fun backRestoresListEvenWithoutDiskAndFailedRefreshDoesNotClearIt() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"Results":[{"Title":"HD","MagnetUri":"magnet:?xt=test"}]}"""))
            server.enqueue(MockResponse().setResponseCode(403))
            val repo = JacredRepository(flowOf(server.url("/").toString()))
            val model = ReleasesViewModel()
            model.load(repo, spec, returning = false)
            val initial = model.results!!
            assertEquals("HD", initial.releases.single().title)
            model.load(repo, spec, returning = true)
            assertSame(initial, model.results)
            assertEquals(1, server.requestCount)
            model.load(repo, spec, returning = false)
            assertEquals(initial.releases, model.results!!.releases)
            assertTrue(model.results!!.error.orEmpty().contains("403"))
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun backAndForthToCurrentFilesDoesNotLoopFailedRequests() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(MockResponse().setBody("""{"Results":[{"Title":"HD","MagnetUri":"magnet:?xt=test"}]}"""))
            val repo = JacredRepository(flowOf(server.url("/").toString()))
            val model = ReleasesViewModel()
            repeat(3) { model.load(repo, spec, returning = true) }
            assertTrue(model.results!!.releases.isEmpty())
            assertEquals(1, server.requestCount)
            model.load(repo, spec, returning = false)
            assertEquals("HD", model.results!!.releases.single().title)
            assertNull(model.results!!.error)
        }
    }
}
