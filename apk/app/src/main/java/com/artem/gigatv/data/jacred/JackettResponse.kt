package com.artem.gigatv.data.jacred

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

@Serializable
internal data class JackettResponse(@SerialName("Results") val results: List<JackettTorrent>)

@Serializable
internal data class JackettTorrent(
    @SerialName("Tracker") val tracker: String = "",
    @SerialName("Details") val details: String = "",
    @SerialName("Title") val title: String = "",
    @SerialName("Size") val size: Long = 0,
    @SerialName("PublishDate") val date: String = "",
    @SerialName("Seeders") val seeders: Int = 0,
    @SerialName("Peers") val peers: Int = 0,
    @SerialName("MagnetUri") val magnet: String = "",
    @SerialName("Link") val link: String = "",
    @SerialName("Category") val category: JsonElement? = null,
    val info: JacredTorrent? = null
) {
    fun toTorrent(): JacredTorrent {
        val meta = info ?: JacredTorrent()
        val categories = (if (category is JsonArray) category.toList() else listOfNotNull(category))
            .mapNotNull { (it as? JsonPrimitive)?.intOrNull }
        val types = buildList {
            if (categories.any { it in 2000..2999 }) add("movie")
            if (categories.any { it in 5000..5999 }) add("serial")
        }
        val guessedQuality = Regex("(?i)(2160|1080|720|480)[pi]").find(title)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return meta.copy(tracker = tracker, url = details, title = title, size = size,
            createTime = date, sid = seeders, pir = peers,
            magnet = magnet.ifBlank { link },
            quality = meta.quality.takeIf { it > 0 } ?: guessedQuality,
            types = meta.types.ifEmpty { types })
    }
}
