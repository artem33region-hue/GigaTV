package com.artem.gigatv.ui.home

import com.artem.gigatv.data.cinemeta.CinemetaHttpFailure
import com.artem.gigatv.data.cinemeta.EmptyCatalogException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogFailureMessageTest {
    @Test fun catalogErrorsExplainTheFailureWithoutShowingRawNetworkData() {
        val cases = listOf(
            UnknownHostException("private") to "DNS",
            SocketTimeoutException("private") to "вовремя",
            SSLHandshakeException("private") to "дату и время",
            CinemetaHttpFailure(403) to "HTTP 403",
            EmptyCatalogException() to "пустой каталог",
            SerializationException("private") to "прочитать",
            IOException("private") to "интернет"
        )
        for ((error, expected) in cases) {
            val message = catalogFailureMessage(error)
            assertTrue(message, message.contains(expected))
            assertFalse(message, message.contains("private"))
        }
    }
}
