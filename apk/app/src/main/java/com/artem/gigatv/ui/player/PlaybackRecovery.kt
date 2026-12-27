package com.artem.gigatv.ui.player

import androidx.media3.common.PlaybackException

/** Only one automatic decoder restart per open player, even if the file is broken. */
internal class PlaybackRecovery {
    private var attempted = false
    private var protectedPositionMs = 0L
    private var ready = false

    fun preparing(positionMs: Long) {
        protectedPositionMs = maxOf(protectedPositionMs, positionMs)
        ready = false
    }

    fun onReady() {
        ready = true
    }

    fun onUserSeek() {
        protectedPositionMs = 0
    }

    fun positionForRetry(currentMs: Long): Long = maxOf(currentMs, protectedPositionMs)

    // A failed prepare or the ten seconds of replay must not move the bookmark back.
    fun canSave(currentMs: Long, durationMs: Long): Boolean =
        ready && durationMs > 0 && currentMs > 0 && currentMs >= protectedPositionMs

    fun recover(errorCode: Int, currentMs: Long, live: Boolean): Long? {
        if (attempted || live || !isDecoderFailure(errorCode)) return null
        val position = positionForRetry(currentMs)
        if (position <= 0) return null
        attempted = true
        preparing(position)
        return (position - 10_000L).coerceAtLeast(0L)
    }
}

internal fun isDecoderFailure(code: Int): Boolean = when (code) {
    PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK,
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED -> true
    else -> false
}
