package com.artem.gigatv.ui.tv

import com.artem.gigatv.data.tv.LiveSource
import org.junit.Assert.*
import org.junit.Test

class LivePlaybackTest {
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
