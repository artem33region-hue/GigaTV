package com.artem.gigatv.data.tv

import com.artem.gigatv.APP_USER_AGENT
import com.artem.gigatv.data.net.awaitParsed
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

internal class LiveAccessDenied : IOException()

internal object LiveStreamResolver {
    private const val MAX_BYTES = 1024 * 1024L
    private val client = OkHttpClient.Builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    suspend fun resolve(channel: TvChannel, source: LiveSource): String = resolve(channel, source, client)

    internal suspend fun resolve(channel: TvChannel, source: LiveSource, calls: Call.Factory): String {
        require(source in channel.sources)
        return when (source) {
            LiveSource.CTC -> throw IllegalArgumentException("СТС использует веб-плеер телеканала")
            LiveSource.NTV -> "https://cdn.ntv.ru/ntv0_hd/index.m3u8".takeIf { source.acceptsUrl(it) }
            LiveSource.SMOTRIM -> {
                val id = requireNotNull(channel.smotrimId)
                val root = calls.fetch("https://player-api.smotrim.ru/api/v1/channel/$id")
                val data = root["data"] as? JsonObject ?: throw LiveAccessDenied()
                if (root["status"] != JsonPrimitive("OK") || root["notice"] != JsonNull ||
                    (root["auth"] as? JsonObject)?.get("code") != JsonPrimitive(0) ||
                    data["isEnabledToEmbed"] != JsonPrimitive(true)
                ) throw LiveAccessDenied()
                if (data["id"] != JsonPrimitive(id)) throw IOException()
                (data["streams"] as? JsonObject)?.playlist("m3u8", source)
            }
            LiveSource.RUTUBE -> {
                val id = channel.id
                // Без адреса страницы сервис вернёт права для своего сайта вместо встраивания.
                val root = calls.fetch("https://rutube.ru/api/play/options/$id/" +
                    "?referer=https%3A%2F%2Fappassets.androidplatform.net%2F")
                if ((root["acl_access"] as? JsonObject)?.get("allowed") != JsonPrimitive(true) ||
                    root["drm_token"] != JsonNull || (root["limits"] as? JsonArray)?.isEmpty() != true
                ) throw LiveAccessDenied()
                if (root["video_id"] != JsonPrimitive(id) || root["stream_type"] != JsonPrimitive("broadcast") ||
                    root["has_video"] != JsonPrimitive(true)
                ) throw IOException()
                val streams = root["live_streams"] as? JsonObject
                (streams?.get("hls") as? JsonArray)?.firstNotNullOfOrNull { item ->
                    if (item is JsonObject && item["is_video"] == JsonPrimitive(true) &&
                        item["is_audio"] == JsonPrimitive(true)
                    ) item.playlist("url", source) else null
                }
            }
        } ?: throw IOException()
    }

    private fun JsonObject.playlist(key: String, source: LiveSource): String? =
        (get(key) as? JsonPrimitive)?.content?.takeIf {
            source.acceptsUrl(it) && it.toHttpUrlOrNull()?.encodedPath?.endsWith(".m3u8", ignoreCase = true) == true
        }

    private suspend fun Call.Factory.fetch(url: String): JsonObject {
        val request = Request.Builder().url(url)
            .header("User-Agent", APP_USER_AGENT)
            .header("Cache-Control", "no-cache, no-store")
            .build()
        return newCall(request).awaitParsed { response ->
            when (response.code) {
                401, 403, 404, 451 -> throw LiveAccessDenied()
                200 -> Unit
                else -> throw IOException("HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException()
            val input = body.source()
            if (body.contentLength() > MAX_BYTES || input.request(MAX_BYTES + 1)) throw IOException()
            try {
                Json.parseToJsonElement(input.readUtf8()) as? JsonObject ?: throw IOException()
            } catch (_: IllegalArgumentException) {
                // Исключение JSON может включать фрагмент временного адреса эфира.
                throw IOException()
            }
        }
    }
}
