package com.artem.gigatv.data.jacred

import com.artem.gigatv.data.SettingsRepository
import com.artem.gigatv.data.net.awaitParsed
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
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
        .build()
) {
    constructor(settings: SettingsRepository) : this(settings.jacredUrl)

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private enum class Api { JACKETT, NATIVE }
    @Volatile private var preferred: Pair<String, Api>? = null
    private class HttpFailure(val code: Int) : Exception(when (code) {
        429 -> "Сервис ограничивает частоту запросов. Повторите поиск позже."
        401, 403 -> "Сервис требует доступ. Проверьте настройки JacRed."
        404 -> "API поиска не найден (HTTP 404). Проверьте адрес JacRed."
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
        val body = client.newCall(Request.Builder().url(url).build()).awaitParsed { response ->
            if (!response.isSuccessful) throw HttpFailure(response.code)
            response.body?.string().orEmpty()
        }
        val start = body.trimStart()
        if (api == Api.JACKETT && start.startsWith("{")) {
            return json.decodeFromString<JackettResponse>(body).results.map { it.toTorrent() }
        }
        if (api == Api.NATIVE && start.startsWith("[")) return json.decodeFromString(body)
        error("Сервис вернул неподдерживаемый ответ. Проверьте адрес JacRed.")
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

    /**
     * Ищет раздачи по названию и отсеивает заведомо чужие: сериалы для фильма
     * и наоборот, а для фильмов — ещё и другой год. Сортировка по числу сидов.
     */
    suspend fun search(
        title: String,
        year: String,
        series: Boolean
    ): Result<List<JacredTorrent>> = withContext(Dispatchers.IO) {
        if (title.isBlank()) return@withContext Result.success(emptyList())
        runCatching {
            val all = fetchCompatible(baseUrl(), title)
            val wantYear = year.take(4).toIntOrNull()
            all.asSequence()
                .filter { it.magnet.isNotBlank() }
                .filter { it.matchesCategory(series) }
                // У сериала год раздачи — это год сезона, он законно не совпадает.
                .filter { series || wantYear == null || it.relased == 0 || it.relased == wantYear }
                // JacRed отдаёт дубли одной раздачи; одинаковый magnet — это ещё и
                // повторяющийся ключ в LazyColumn, что роняет отрисовку.
                .distinctBy { it.magnet }
                .sortedByDescending { it.sid }
                .toList()
        }.onFailure { if (it is CancellationException) throw it }
    }
}
