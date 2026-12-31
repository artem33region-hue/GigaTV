package com.artem.gigatv.ui.tv

import com.artem.gigatv.data.tv.LiveSource

internal const val LIVE_ROUTE = "live/{id}"

// Эфир остаётся в разделе «TV каналы». Скрытие панели включается только явно.
internal fun railSelection(route: String, topLevel: Boolean, liveFullscreen: Boolean): String? = when {
    topLevel -> route
    route == LIVE_ROUTE && !liveFullscreen -> "tv"
    else -> null
}

internal enum class LivePhase { Connecting, Buffering, AwaitingVideo, Playing, Paused, Suppressed }

internal fun livePhase(paused: Boolean, running: Boolean, firstFrame: Boolean, suppressed: Boolean = false): LivePhase = when {
    paused -> LivePhase.Paused
    suppressed -> LivePhase.Suppressed
    !running -> LivePhase.Buffering
    !firstFrame -> LivePhase.AwaitingVideo
    else -> LivePhase.Playing
}

internal enum class LiveFailure(val message: String) {
    ACCESS("Канал ограничил показ в приложении. Попробуйте открыть эфир у вещателя."),
    VIDEO("Не удалось показать изображение. Попробуйте открыть эфир у вещателя."),
    CONNECTION("Не удалось подключиться к эфиру. Проверьте сеть или повторите попытку."),
    TIMEOUT("Канал долго не отвечает. Повторите попытку или выберите другой канал.")
}

internal data class LiveAttempt(val source: LiveSource, val lowQuality: Boolean = false) {
    // Один повтор с меньшей нагрузкой на декодер, затем только следующие
    // источники этого канала. Не зацикливаемся на неработающей трансляции.
    fun next(sources: List<LiveSource>, failure: LiveFailure): LiveAttempt? {
        if (failure == LiveFailure.VIDEO && !lowQuality) return copy(lowQuality = true)
        val index = sources.indexOf(source)
        if (index < 0) return null
        return sources.getOrNull(index + 1)?.let { LiveAttempt(it) }
    }
}
