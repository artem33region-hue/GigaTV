package com.artem.gigatv.ui.player

import androidx.media3.common.PlaybackException
import org.junit.Assert.*
import org.junit.Test

class PlaybackRecoveryTest {
    @Test fun runtimeFailureAtResumeRestartsOnceTenSecondsEarlier() {
        val recovery = PlaybackRecovery()
        recovery.preparing(3_016_000)
        assertEquals(3_006_000L, recovery.recover(PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK, 3_016_000, false))
        recovery.preparing(3_006_000)
        recovery.onReady()
        assertNull(recovery.recover(PlaybackException.ERROR_CODE_DECODING_FAILED, 3_011_000, false))
        assertEquals(3_016_000L, recovery.positionForRetry(3_011_000))
    }

    @Test fun resumeUsesBookmarkIfPlayerLostItsPosition() {
        val recovery = PlaybackRecovery()
        recovery.preparing(3_016_000)
        assertEquals(3_006_000L, recovery.recover(PlaybackException.ERROR_CODE_DECODING_FAILED, 0, false))
        assertFalse(recovery.canSave(3_017_000, 8_587_000))
        recovery.onReady()
        assertFalse(recovery.canSave(3_010_000, 8_587_000))
        assertTrue(recovery.canSave(3_017_000, 8_587_000))
        recovery.onUserSeek()
        assertTrue(recovery.canSave(60_000, 8_587_000))
    }

    @Test fun handlesReclaimedDecoderAndDoesNotSeekBeforeStart() {
        val recovery = PlaybackRecovery()
        recovery.onReady()
        assertEquals(0L, recovery.recover(PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED, 8_000, false))
        assertEquals(8_000L, recovery.positionForRetry(0))
    }

    @Test fun noAutomaticRetryForNetworkErrorsUnsupportedContentOrLiveStreams() {
        val recovery = PlaybackRecovery()
        assertNull(recovery.recover(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, 60_000, false))
        assertNull(recovery.recover(PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, 60_000, false))
        assertNull(recovery.recover(PlaybackException.ERROR_CODE_DECODING_FAILED, 60_000, true))
        assertNull(recovery.recover(PlaybackException.ERROR_CODE_DECODING_FAILED, 0, false))
        assertEquals(50_000L, recovery.recover(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, 60_000, false))
    }
}
