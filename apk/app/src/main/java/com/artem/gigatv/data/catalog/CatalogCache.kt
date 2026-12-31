package com.artem.gigatv.data.catalog

import android.content.Context
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class CachedRow(val title: String, val movies: List<CatalogMovie>)

/**
 * Дисковый кэш рядов главного экрана: при запуске карточки показываются сразу
 * из последнего успешного ответа, а свежие данные подменяют их в фоне.
 */
class CatalogCache internal constructor(private val file: File) {
    constructor(context: Context) : this(File(context.cacheDir, "catalog_rows.json"))

    private val json = Json { ignoreUnknownKeys = true }

    // При открытии фильма запросы остальных рядов могут отмениться до записи на диск.
    @Volatile
    private var latest: CatalogRows? = null

    fun remember(rows: CatalogRows) {
        latest = rows
    }

    fun read(): CatalogRows = latest ?: runCatching {
        if (!file.exists()) return emptyList()
        // В кэше предыдущих версий могут быть дубли ключей LazyRow.
        json.decodeFromString<List<CachedRow>>(file.readText()).mapNotNull { row ->
            val movies = row.movies.filter { it.id > 0 && it.title.isNotBlank() }
                .distinctBy { Triple(it.source, it.isSeries, it.id) }
            if (movies.isEmpty()) null else row.title to movies
        }.distinctBy { it.first }
    }.getOrDefault(emptyList())

    fun write(rows: CatalogRows) {
        remember(rows)
        runCatching {
            file.writeText(
                json.encodeToString(rows.map { CachedRow(it.first, it.second) })
            )
        }
    }
}
