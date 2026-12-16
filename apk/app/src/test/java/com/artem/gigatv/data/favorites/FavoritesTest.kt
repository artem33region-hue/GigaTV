package com.artem.gigatv.data.favorites

import org.junit.Assert.assertEquals
import org.junit.Test

class FavoritesTest {
    private val movie = FavoriteItem(source = "tmdb", id = 12, title = "Фильм")

    @Test fun repeatedActionKeepsTheRequestedState() {
        val saved = emptyList<FavoriteItem>().withFavorite(movie, true)
        assertEquals(listOf(movie), saved.withFavorite(movie, true))
        val removed = saved.withFavorite(movie, false)
        assertEquals(emptyList<FavoriteItem>(), removed)
        assertEquals(removed, removed.withFavorite(movie, false))
    }

    @Test fun removalUsesSourceTypeAndIdEvenIfTitleChanges() {
        val series = movie.copy(series = true)
        val otherSource = movie.copy(source = "cinemeta")
        val saved = listOf(series, movie, otherSource)
        assertEquals(
            listOf(series, otherSource),
            saved.withFavorite(movie.copy(title = "Новое название"), false)
        )
    }

    @Test fun localItemsWithTheSameTitleAreIdentifiedByUrl() {
        val first = FavoriteItem(source = FavoriteItem.SOURCE_LOCAL, title = "Фильм", url = "file:///one")
        val second = first.copy(url = "file:///two")
        val saved = listOf(movie, first).withFavorite(second, true)
        assertEquals(listOf(movie, second), saved.withFavorite(first, false))
    }
}
