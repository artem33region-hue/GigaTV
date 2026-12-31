package com.artem.gigatv.data.tv

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val videoId = Regex("[0-9a-f]{32}")

internal enum class LiveSource { SMOTRIM, NTV, RUTUBE }

// Проверяем также дочерние плейлисты, сегменты и ключи из HLS.
internal fun LiveSource.acceptsUrl(url: String): Boolean {
    val uri = url.toHttpUrlOrNull() ?: return false
    if (!uri.isHttps || uri.port != 443 || uri.username.isNotEmpty() || uri.password.isNotEmpty()) return false
    return when (this) {
        LiveSource.SMOTRIM -> uri.host == "live.smotrim.ru"
        LiveSource.NTV -> uri.host == "cdn.ntv.ru"
        LiveSource.RUTUBE -> uri.host.endsWith(".rutube.ru") || uri.host.endsWith(".rtbcdn.ru")
    }
}

internal data class TvChannel(
    val name: String,
    val rutubeId: String?,
    val logoUrl: String,
    val website: String? = null,
    val smotrimId: Int? = null,
    val sources: List<LiveSource> = when {
        smotrimId != null -> listOf(LiveSource.SMOTRIM, LiveSource.RUTUBE)
        rutubeId != null -> listOf(LiveSource.RUTUBE)
        else -> emptyList()
    }
) {
    init {
        require(rutubeId == null || videoId.matches(rutubeId))
        require(website != null || rutubeId != null)
        require(sources.isEmpty() || rutubeId != null)
        require(LiveSource.SMOTRIM !in sources || smotrimId != null)
    }

    val pageUrl: String get() = website ?: "https://rutube.ru/live/video/$rutubeId/"
}

// Открытые эфиры с https://rutube.ru/feeds/live/ и страницы вещателей.
// Временные ссылки получаем при запуске. Каналы без разрешения на
// встраивание и без собственного открытого эфира открываются отдельно.
internal val tvChannels = listOf(
    TvChannel("Россия 1", "2742a3c42be661ea732705f80adb7bdd",
        "https://pic.rtbcdn.ru/user/2025-02-24/59/f2/59f297ee687a9efe83c248bb2cf17911.jpg",
        "https://smotrim.ru/channel/1", smotrimId = 1),
    TvChannel("Первый канал", "c58f502c7bb34a8fcdd976b221fca292",
        "https://pic.rtbcdn.ru/user/63/a2/63a2eb1886a45be2b1da64729397230c.jpg",
        "https://www.1tv.ru/live", sources = emptyList()),
    TvChannel("НТВ", "c37cd74192c6bc3d6cd6077c0c4fd686",
        "https://pic.rtbcdn.ru/user/1f/ec/1fec36d83dfaabbf819c84a5cb044858.jpg",
        "https://www.ntv.ru/air/", sources = listOf(LiveSource.NTV)),
    TvChannel("Матч ТВ", "11bbbec75a2ceb8cf446ad16813c6eec",
        "https://pic.rtbcdn.ru/user/2026-02-27/64/39/64397155c301d1b9806907f1719f887e.jpg",
        "https://matchtv.ru/on-air", sources = emptyList()),
    TvChannel("Россия 24", "ad6ba2e9e587406b29978b861b7b7dd1",
        "https://pic.rtbcdn.ru/user/2025-02-24/0a/86/0a86697fc1a160f1f63793578b64bfc9.jpg",
        "https://smotrim.ru/channel/3", smotrimId = 3),
    TvChannel("Россия Культура", "d0c0d69362edfbe706cb82d973439bb5",
        "https://pic.rtbcdn.ru/user/2025-02-24/92/f4/92f4d552d5bba89a37690873515d4211.jpg",
        "https://smotrim.ru/channel/4", smotrimId = 4),
    TvChannel("ОТР", "faa934385b83f9e8a92f5484defae5fa",
        "https://pic.rtbcdn.ru/userchannel/2026-12-28/68/fd/68fd949756003cae1c0edeb74775da61.jpg",
        "https://otr-online.ru/online"),
    TvChannel("ТНТ", "546602986e6a424d74d594876ddb3f04",
        "https://pic.rtbcdn.ru/user/7b/0e/7b0eff0bb0664dd72c544191a27bc615.jpg",
        "https://tnt-online.ru/live"),
    TvChannel("Пятница!", "9f87a9a0cecbe773be6fddcbd93585ac",
        "https://pic.rtbcdn.ru/userchannel/2026-12-22/b1/de/b1def3d78725483853f5a5515f784d69.jpg"),
    TvChannel("ТВ-3", "7bf12d9c050f9a7ef3728db5730432ae",
        "https://pic.rtbcdn.ru/user/9c/f9/9cf9a35ef44db905f86510421510b99d.jpg"),
    TvChannel("МУЗ-ТВ", "df6fe73494a26f74da51573fd97b9baa",
        "https://pic.rtbcdn.ru/user/04/c9/04c99cd18d31ebeff6794da2d3fbf374.png",
        "https://muz-tv.ru/online/"),
    TvChannel("2х2", "392b4686b770bae2da6bf5ac4574add5",
        "https://pic.rtbcdn.ru/user/16/e2/16e20d402f51aab16e52e9bb29e9d89b.jpg"),
    TvChannel("ЧЕ!", "5bbff90167d1b1d88fda92376ec7a651",
        "https://pic.rtbcdn.ru/user/2025-04-02/9f/6c/9f6ce6521ba7b5cc82aa668c5feb9544.jpg"),
    TvChannel("Звезда", "5ab908fccfac5bb43ef2b1e4182256b0",
        "https://pic.rtbcdn.ru/user/b1/98/b1983851416b1ac8d09cb5f82fd0e0cc.jpeg"),
    TvChannel("МИР", "afef67d151b5a607dee1ef0aa299a52c",
        "https://pic.rtbcdn.ru/user/2026-01-14/7a/e4/7ae473d56ae5c038ce3c472a340f47a6.jpg",
        "https://mir24.tv/live"),
    TvChannel("СПАС", "2bbfa9ebf9d79ade480d7281fcef1008",
        "https://pic.rtbcdn.ru/user/2025-08-26/9b/d9/9bd9372e6d0f3a93cc41df3660133ad2.jpg",
        "https://spastv.ru/efir/"),
    TvChannel("Москва 24", "ca70d39eba2e8771358bbcb4bfbad860",
        "https://pic.rtbcdn.ru/userchannel/2026-12-28/f4/0c/f40c56855b7a1a94501e2c18127b1260.jpg",
        "https://www.m24.ru/live"),
    TvChannel("РБК", "88f6485ee28d56daf13302ac6fe3d931",
        "https://pic.rtbcdn.ru/user/1f/79/1f7921d6d623ef9459152aefef2dd3e7.jpg"),
    TvChannel("Пятый канал", null,
        "https://pic.rtbcdn.ru/user/ff/64/ff64a51d68312512bfbf77c06c28d23b.jpg",
        "https://www.5-tv.ru/live/"),
    TvChannel("РЕН ТВ", null,
        "https://pic.rtbcdn.ru/user/a4/58/a458f9df89993ec2b63b91c1b36dad14.png",
        "https://ren.tv/live"),
    TvChannel("ТВ Центр", null,
        "https://pic.rtbcdn.ru/user/2026-05-19/36/6c/366c9c1841e5f735507460f436167a8e.jpg",
        "https://www.tvc.ru/live"),
    TvChannel("СТС", null,
        "https://pic.rtbcdn.ru/user/2026-01-15/9e/97/9e9734bce93945cd806ccca301bd7fbe.jpg",
        "https://ctc.ru/online/"),
    TvChannel("Домашний", null,
        "https://pic.rtbcdn.ru/user/2026-07-06/64/bc/64bcf5fbd9b70b3ce7d7f21428d66eae.jpg",
        "https://domashniy.ru/online"),
    TvChannel("Карусель", null,
        "https://www.karusel-tv.ru/images/icons/apple-touch-icon.png",
        "https://www.karusel-tv.ru/live")
)

internal val liveChannels = tvChannels.filter { it.sources.isNotEmpty() }
internal val externalChannels = tvChannels.filter { it.sources.isEmpty() }

internal fun adjacentChannel(channel: TvChannel, step: Int): TvChannel {
    val index = liveChannels.indexOf(channel)
    require(index >= 0 && (step == 1 || step == -1))
    return liveChannels[(index + step + liveChannels.size) % liveChannels.size]
}
