package com.artem.gigatv.ui.tv

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import com.artem.gigatv.data.tv.LiveSource
import org.junit.Assert.*
import org.junit.Test

class LivePlaybackTest {
    @Test fun liveTvDisablesOnlySubtitlesInBothQualityModes() {
        val original = TrackSelectionParameters.Builder().setMaxVideoSize(1920, 1080).build()
        for (lowQuality in listOf(false, true)) {
            val live = original.forLiveTv(lowQuality)
            assertEquals(setOf(C.TRACK_TYPE_TEXT), live.disabledTrackTypes)
            assertEquals(if (lowQuality) 1024 else 1920, live.maxVideoWidth)
            assertEquals(if (lowQuality) 576 else 1080, live.maxVideoHeight)
            assertEquals(lowQuality, live.forceLowestBitrate)
        }
        assertTrue(original.disabledTrackTypes.isEmpty())
    }

    @Test fun ctcWaitsForVideoWhenWebViewSupportsIt() {
        assertTrue(ctcCanShow("\"playing\"", watchVideo = true))
        assertFalse(ctcCanShow("\"fitted\"", watchVideo = true))
        assertTrue(ctcCanShow("\"fitted\"", watchVideo = false))
        for (result in listOf(null, "false", "null", "\"error\"")) {
            assertFalse(ctcCanShow(result, watchVideo = true))
            assertFalse(ctcCanShow(result, watchVideo = false))
        }
    }

    @Test fun ctcStopsOnlyOnDocumentFailuresAndHasNoFallback() {
        assertTrue(ctcDocument(true, "https://ctc.ru/online/"))
        assertTrue(ctcDocument(false, "https://player.mediavitrina.ru/ctc/ctcmedia_web/player.html?param=1"))
        for (url in listOf("https://ctc.ru/favicon.ico", "https://ctc.ru/online/",
            "https://player.mediavitrina.ru/ctc/logo.png", "https://other.org/ctc/ctcmedia_web/player.html",
            "https://player.mediavitrina.ru/other/ctcmedia_web/player.html", "about:blank")) {
            assertFalse(url, ctcDocument(false, url))
        }
        for (failure in LiveFailure.entries) {
            assertNull(LiveAttempt(LiveSource.CTC).next(listOf(LiveSource.CTC), failure))
        }
    }

    @Test fun channelGridAndFullscreenPlaybackKeepTheSameHostWidth() {
        assertFalse(needsHostRailInset("tv", topLevel = true))
        assertFalse(needsHostRailInset(LIVE_ROUTE, topLevel = false))
        assertFalse(needsHostRailInset("player/{data}", topLevel = false))
        assertTrue(needsHostRailInset("home", topLevel = true))
        assertTrue(needsHostRailInset("search", topLevel = true))
    }

    @Test fun playbackRequiresBothRunningPlayerAndFirstFrame() {
        assertEquals(LivePhase.Buffering, livePhase(false, false, false))
        assertEquals(LivePhase.AwaitingVideo, livePhase(false, true, false))
        assertEquals(LivePhase.Playing, livePhase(false, true, true))
        assertEquals(LivePhase.Buffering, livePhase(false, false, true))
        assertEquals(LivePhase.Paused, livePhase(true, true, false))
        assertEquals(LivePhase.Paused, livePhase(true, false, true))
        assertEquals(LivePhase.Suppressed, livePhase(false, false, true, suppressed = true))
        assertEquals(LivePhase.Suppressed, livePhase(false, false, false, suppressed = true))
    }

    @Test fun videoFailureRetriesOncePerSourceThenStops() {
        val sources = listOf(LiveSource.SMOTRIM, LiveSource.RUTUBE)
        val first = LiveAttempt(LiveSource.SMOTRIM)
        val sd = first.next(sources, LiveFailure.VIDEO)!!
        assertEquals(first.copy(lowQuality = true), sd)
        val backup = sd.next(sources, LiveFailure.VIDEO)!!
        assertEquals(LiveAttempt(LiveSource.RUTUBE), backup)
        val last = backup.next(sources, LiveFailure.VIDEO)!!
        assertEquals(backup.copy(lowQuality = true), last)
        assertNull(last.next(sources, LiveFailure.VIDEO))
    }

    @Test fun connectionAndAccessErrorsNeverRetryLowerQualityOnThatSource() {
        val sources = listOf(LiveSource.SMOTRIM, LiveSource.RUTUBE)
        for (cause in listOf(LiveFailure.ACCESS, LiveFailure.CONNECTION, LiveFailure.TIMEOUT)) {
            val next = LiveAttempt(LiveSource.SMOTRIM).next(sources, cause)
            assertEquals(LiveAttempt(LiveSource.RUTUBE), next)
            assertNull(next!!.next(sources, cause))
            assertNull(LiveAttempt(LiveSource.NTV).next(listOf(LiveSource.NTV), cause))
        }
    }
}
