package com.artem.gigatv.data.cinemeta

import com.artem.gigatv.APP_USER_AGENT
import com.artem.gigatv.data.catalog.CatalogMovie
import com.artem.gigatv.data.catalog.CatalogRepository
import com.artem.gigatv.data.catalog.CatalogRows
import com.artem.gigatv.data.net.awaitParsed
import java.io.IOException
import java.io.InterruptedIOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
data class CinemetaItem(
    val id: String = "",
    val name: String = "",
    val type: String = "",
    val poster: String? = null,
    val background: String? = null,
    val description: String? = null,
    val year: String? = null,
    val releaseInfo: String? = null,
    val imdbRating: String? = null,
    val runtime: String? = null,
    val genres: List<String> = emptyList(),
    @SerialName("moviedb_id") val moviedbId: Int? = null
) {
    /** id вида tt0133093 → 133093, чтобы уложиться в числовой id каталога. */
    val numericId: Int get() = id.removePrefix("tt").toIntOrNull() ?: 0

    fun toCatalog(): CatalogMovie = CatalogMovie(
        id = numericId,
        source = CatalogRepository.SRC_CINEMETA,
        title = name,
        isSeries = type == "series",
        poster = poster,
        backdrop = background,
        year = (year ?: releaseInfo).orEmpty().take(4),
        overview = description.orEmpty(),
        rating = imdbRating?.toDoubleOrNull() ?: 0.0,
        runtime = runtime?.filter { it.isDigit() }?.toIntOrNull(),
        genres = genres,
        tmdbId = moviedbId
    )
}

@Serializable
private data class CatalogResponse(val metas: List<JsonElement>)

@Serializable
private data class MetaResponse(val meta: CinemetaItem? = null)

private const val DEFAULT_URL = "https://v3-cinemeta.strem.io"
private const val CATALOG_URL = "https://cinemeta-catalogs.strem.io"

internal class CinemetaHttpFailure(val status: Int) : IOException("Cinemeta: HTTP $status")
internal class EmptyCatalogException : IOException("Cinemeta: нет карточек")

/** Основной каталог без ключа и запасной источник при недоступности TMDB. */
class CinemetaRepository(
    private val baseUrl: String = DEFAULT_URL,
    private val suppliedClient: OkHttpClient? = null,
    private val reportFailure: (String, Exception) -> Unit = { type, error ->
        android.util.Log.w("GigaTvSearch", "Cinemeta $type search failed", error)
    }
) {

    // На части ТВ IPv6 тормозит. Сохраняем его для сетей без рабочего IPv4.
    private val ipv4First = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> =
            Dns.SYSTEM.lookup(hostname).sortedBy { it !is Inet4Address }
    }

    private val client = suppliedClient ?: OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .dns(ipv4First)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun get(path: String, directUrl: String? = null): String {
        val request = Request.Builder().url("${baseUrl.trimEnd('/')}$path")
            .header("User-Agent", APP_USER_AGENT)
        suspend fun fetch(): String {
            val call = client.newCall(request.build())
            // Обе попытки главной укладываются в прежний бюджет в 25 секунд.
            if (directUrl != null) call.timeout().timeout(12, TimeUnit.SECONDS)
            return call.awaitParsed { response ->
                if (!response.isSuccessful) throw CinemetaHttpFailure(response.code)
                response.body?.string() ?: throw IOException("Cinemeta: пустой ответ")
            }
        }
        try {
            return fetch()
        } catch (e: IOException) {
            // Для главной при недоступности узла перенаправления пробуем адрес
            // назначения Cinemeta. Не повторяем 4xx и ошибки сертификатов.
            when (e) {
                is CinemetaHttpFailure -> if (e.status !in 500..599) throw e
                is UnknownHostException, is SocketException, is InterruptedIOException ->
                    if (directUrl == null) throw e
                else -> throw e
            }
            delay(350)
            if (directUrl != null) request.url(directUrl)
            request.header("Cache-Control", "no-cache")
            return fetch()
        }
    }

    private suspend fun catalog(path: String, directUrl: String? = null): List<CinemetaItem> {
        val body = get(path, directUrl)
        val metas = json.decodeFromString(CatalogResponse.serializer(), body).metas
        // Одна битая карточка не должна скрывать весь ряд.
        val items = metas.mapNotNull { element ->
            try {
                json.decodeFromJsonElement(CinemetaItem.serializer(), element)
                    .takeIf { it.numericId > 0 && it.name.isNotBlank() }
            } catch (_: IllegalArgumentException) {
                null
            }
        }.distinctBy { it.numericId }
        if (metas.isNotEmpty() && items.isEmpty()) {
            throw SerializationException("Cinemeta: нет корректных карточек")
        }
        return items
    }

    /** Ряды главного экрана; порядок задаёт порядок на экране. */
    private val homeRowSpecs = listOf(
        "Популярные фильмы" to "/catalog/movie/top.json",
        "Популярные сериалы" to "/catalog/series/top.json",
        "Высокий рейтинг IMDb" to "/catalog/movie/imdbRating.json"
    )

    /** Публикуем каждый готовый ряд, оставляя сохранённые карточки до замены. */
    suspend fun homeRows(
        cached: CatalogRows = emptyList(),
        onRows: suspend (CatalogRows) -> Unit = {}
    ): CatalogRows = withContext(Dispatchers.IO) {
        val slots = homeRowSpecs.map { (title, _) ->
            cached.firstOrNull { (name, movies) ->
                name == title && movies.isNotEmpty() && movies.all { it.source == CatalogRepository.SRC_CINEMETA }
            }
        }.toMutableList()
        val lock = Mutex()
        var updated = false
        val failures = homeRowSpecs.mapIndexed { index, (title, path) ->
            async {
                val direct = if (baseUrl == DEFAULT_URL) {
                    val catalogId = path.substringAfterLast('/').removeSuffix(".json")
                    "$CATALOG_URL/$catalogId$path"
                } else null
                val movies = try {
                    catalog(path, direct).map { it.toCatalog() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@async e
                }
                if (movies.isNotEmpty()) lock.withLock {
                    updated = true
                    slots[index] = title to movies
                    onRows(slots.filterNotNull())
                }
                null
            }
        }.awaitAll().filterNotNull()
        if (!updated) throw failures.firstOrNull() ?: EmptyCatalogException()
        slots.filterNotNull()
    }

    suspend fun search(query: String): List<CatalogMovie> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        val results = listOf("movie", "series").map { type ->
            async {
                try {
                    Result.success(catalog("/catalog/$type/top/search=$q.json"))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    reportFailure(type, e)
                    Result.failure<List<CinemetaItem>>(e)
                }
            }
        }.awaitAll()
        val items = results.flatMap { it.getOrDefault(emptyList()) }
        if (items.isEmpty()) results.firstOrNull { it.isFailure }?.getOrThrow()
        items.map { it.toCatalog() }
    }

    suspend fun byGenre(genre: String, page: Int, series: Boolean): List<CatalogMovie> =
        withContext(Dispatchers.IO) {
            val type = if (series) "series" else "movie"
            val g = URLEncoder.encode(genre, "UTF-8")
            // Extras Stremio-аддонов склеиваются через '&' внутри сегмента пути.
            val skip = if (page > 1) "&skip=${(page - 1) * 100}" else ""
            catalog("/catalog/$type/top/genre=$g$skip.json").map { it.toCatalog() }
        }

    suspend fun details(numericId: Int, series: Boolean): CatalogMovie? =
        withContext(Dispatchers.IO) {
            val type = if (series) "series" else "movie"
            val imdb = "tt" + numericId.toString().padStart(7, '0')
            runCatching {
                val body = get("/meta/$type/$imdb.json")
                json.decodeFromString(MetaResponse.serializer(), body).meta
                    ?.takeIf { it.numericId == numericId && it.name.isNotBlank() }
                    ?.toCatalog()
            }.getOrElse {
                if (it is CancellationException) throw it
                null
            }
        }
}
