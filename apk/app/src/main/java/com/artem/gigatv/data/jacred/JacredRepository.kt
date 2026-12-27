package com.artem.gigatv.data.jacred

import com.artem.gigatv.APP_USER_AGENT
import com.artem.gigatv.data.net.awaitParsed
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Клиент JacRed — поиск торрент-раздач по заранее собранной базе русских
 * трекеров. В отличие от Jackett ничего не обходит вживую, поэтому отвечает
 * быстро, но и знает только то, что успел проиндексировать.
 *
 * Привязки к id Кинопоиска или TMDB в ответе нет — API отдаёт только
 * `name`, `originalname` и год, так что фильм с раздачей сопоставляем сами.
 */
class JacredRepository(
    private val serverUrl: Flow<String>,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build(),
    cacheDirectory: File? = null
) {
    private val cache = cacheDirectory?.let(::JacredCache)
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private enum class Api { JACKETT, NATIVE }
    @Volatile private var preferred: Pair<String, Api>? = null
    private class HttpFailure(val code: Int) : Exception(when (code) {
        429 -> "Сервис ограничивает частоту запросов. Повторите поиск позже."
        401 -> "Для поиска раздач нужна авторизация (HTTP 401)."
        403 -> "Сервер поиска отказал в доступе (HTTP 403)."
        404 -> "Сервис поиска не найден (HTTP 404). Проверьте адрес сервера."
        else -> "HTTP $code"
    })

    private suspend fun baseUrl(): String =
        serverUrl.first().trim().trimEnd('/')

    private suspend fun fetch(base: String, api: Api, title: String): List<JacredTorrent> {
        val path = if (api == Api.JACKETT) "api/v2.0/indexers/all/results" else "api/v1.0/torrents"
        val url = base.toHttpUrl().newBuilder().addPathSegments(path)
            .addQueryParameter(if (api == Api.JACKETT) "Query" else "search", title.trim())
            .apply { if (api == Api.NATIVE) addQueryParameter("exact", "true") }
            .build()
        // Сервер поиска может отклонять стандартный User-Agent OkHttp с HTTP 403.
        val request = Request.Builder().url(url).header("User-Agent", APP_USER_AGENT).build()
        val body = client.newCall(request).awaitParsed { response ->
            if (!response.isSuccessful) throw HttpFailure(response.code)
            response.body?.string().orEmpty()
        }
        val start = body.trimStart()
        if (api == Api.JACKETT && start.startsWith("{")) {
            return json.decodeFromString<JackettResponse>(body).results.map { it.toTorrent() }
        }
        if (api == Api.NATIVE && start.startsWith("[")) return json.decodeFromString(body)
        error("Сервис вернул неподдерживаемый ответ. Проверьте адрес сервера.")
    }

    private suspend fun fetchCompatible(base: String, title: String): List<JacredTorrent> {
        val first = preferred?.takeIf { it.first == base }?.second ?: Api.JACKETT
        val result = try {
            fetch(base, first, title)
        } catch (e: HttpFailure) {
            if (e.code !in setOf(404, 405, 501)) throw e
            val alternative = if (first == Api.JACKETT) Api.NATIVE else Api.JACKETT
            return fetch(base, alternative, title).also { preferred = base to alternative }
        }
        preferred = base to first
        return result
    }

    data class Results(
        val releases: List<JacredTorrent>,
        val saved: Boolean = false,
        val error: String? = null
    )

    /** Возврат из плеера восстанавливает список без запроса. Обновление всегда проверяет сервер. */
    suspend fun search(
        title: String, year: String, series: Boolean, preferSaved: Boolean = false
    ): Results = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext Results(emptyList())
        val query = try {
            JacredQuery(baseUrl(), title.trim(), year.trim(), series)
        } catch (_: IOException) {
            return@withContext Results(emptyList(), error = "Не удалось прочитать настройки поиска раздач.")
        }
        if (preferSaved) cache?.read(query)?.let { return@withContext Results(it, saved = true) }
        val error = try {
            val releases = fetchReleases(query)
            currentCoroutineContext().ensureActive()
            if (releases.isNotEmpty()) {
                cache?.write(query, releases)
                return@withContext Results(releases)
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when (e) {
                is HttpFailure -> e.message
                is IOException -> "Не удаётся связаться с сервером поиска."
                else -> "Не удалось получить список раздач."
            }
        }
        val saved = if (preferSaved) null else cache?.read(query)
        Results(saved.orEmpty(), saved = saved != null, error = error)
    }

    private suspend fun fetchReleases(query: JacredQuery): List<JacredTorrent> {
        val all = fetchCompatible(query.server, query.title)
        val wantYear = query.year.take(4).toIntOrNull()
        return all.asSequence()
            .filter { it.magnet.isNotBlank() }
            .filter { it.matchesCategory(query.series) }
            // У сериала год раздачи — это год сезона, он законно не совпадает.
            .filter { query.series || wantYear == null || it.relased == 0 || it.relased == wantYear }
            // JacRed отдаёт дубли одной раздачи; повторяющийся ключ роняет LazyColumn.
            .distinctBy { it.magnet }
            .sortedByDescending { it.sid }
            .toList()
    }
}
