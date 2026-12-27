package com.artem.gigatv.data.jacred

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JacredCacheTest {
    @get:Rule val temp = TemporaryFolder()
    private val directory get() = File(temp.root, "jacred")
    private val query = JacredQuery("https://example.org/?token=secret", "Search title", "2025", false)
    private val releases = listOf(JacredTorrent(title = "Фильм", magnet = "magnet:?xt=test", sid = 5))

    @Test fun survivesRecreationAndIsolatesRequestsWithoutStoringQuery() {
        JacredCache(directory).write(query, releases)
        val cache = JacredCache(directory)
        assertEquals(releases, cache.read(query))
        assertNull(cache.read(query.copy(server = "https://other.test")))
        assertNull(cache.read(query.copy(title = "Another")))
        assertNull(cache.read(query.copy(year = "2024")))
        assertNull(cache.read(query.copy(series = true)))
        val file = directory.listFiles()!!.single()
        assertTrue(file.name.matches(Regex("[a-f0-9]{64}\\.json")))
        val stored = file.readText()
        assertFalse(stored.contains("secret"))
        assertFalse(stored.contains(query.title))
    }

    @Test fun removesExpiredAndCorruptEntries() {
        val cache = JacredCache(directory)
        cache.write(query, releases)
        val file = directory.listFiles()!!.single()
        assertTrue(file.setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(8)))
        assertNull(cache.read(query))
        assertFalse(file.exists())
        for (bad in listOf("{", "[]", "[{}]", """[{"magnet":"a"},{"magnet":"a"}]""", "x".repeat(2_097_153))) {
            file.writeText(bad)
            assertNull(cache.read(query))
            assertFalse(file.exists())
        }
    }

    @Test fun skipsEmptyAndOversizedResponsesAndReplacesOnSuccess() {
        val cache = JacredCache(directory)
        cache.write(query, releases)
        cache.write(query, emptyList())
        cache.write(query, listOf(releases.single().copy(title = "Я".repeat(1_048_576))))
        assertEquals(releases, cache.read(query))
        val updated = listOf(releases.single().copy(sid = 27))
        cache.write(query, updated)
        assertEquals(updated, cache.read(query))
        assertEquals(1, directory.listFiles()!!.size)
    }

    @Test fun evictsOldestEntriesAndPrunesExpiredOnWrite() {
        val cache = JacredCache(directory)
        cache.write(query, releases)
        val oldest = directory.listFiles()!!.single()
        assertTrue(oldest.setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)))
        repeat(12) { cache.write(query.copy(title = "New $it"), releases) }
        assertNull(cache.read(query))
        assertEquals(12, directory.listFiles()!!.size)
        val expired = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(8)
        directory.listFiles()!!.forEach { assertTrue(it.setLastModified(expired)) }
        cache.write(query, releases)
        assertEquals(1, directory.listFiles()!!.size)
        assertEquals(releases, cache.read(query))
    }

    @Test fun cacheIoFailureDoesNotFailTheSearch() {
        directory.writeText("not a directory")
        val cache = JacredCache(directory)
        cache.write(query, releases)
        assertNull(cache.read(query))
        assertEquals("not a directory", directory.readText())
    }

    @Test fun parallelWritesNeverMixResults() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val entries = (1..8).associate { query.copy(title = "Title $it") to listOf(releases.single().copy(sid = it)) }
            val jobs = entries.map { (key, value) -> pool.submit { JacredCache(directory).write(key, value) } }
            jobs.forEach { it.get(10, TimeUnit.SECONDS) }
            val cache = JacredCache(directory)
            entries.forEach { (key, value) -> assertEquals(value, cache.read(key)) }
        } finally {
            pool.shutdownNow()
        }
    }
}
