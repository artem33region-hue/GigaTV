package com.artem.gigatv.data.catalog

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CatalogCacheTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun duplicateAndInvalidKeysAreRemovedFromOlderCacheFiles() {
        val file = folder.newFile()
        val movie = CatalogMovie(1, "cinemeta", "Film")
        val series = movie.copy(isSeries = true)
        val old = listOf(movie, movie, movie.copy(id = 0), movie.copy(id = 2, title = " "), series)
        CatalogCache(file).write(listOf("Top" to old))
        assertEquals(listOf(movie, series), CatalogCache(file).read().single().second)
    }

    @Test fun firstRowIsAvailableEvenIfNavigationCancelsTheOtherRequests() {
        val file = folder.newFile()
        val cache = CatalogCache(file)
        val first = listOf("Top" to listOf(CatalogMovie(1, "cinemeta", "Film")))
        cache.remember(first)
        assertEquals(first, cache.read())
        assertEquals(0L, file.length())
    }
}
