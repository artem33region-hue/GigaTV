package com.artem.gigatv.ui.update

import com.artem.gigatv.BuildConfig
import com.artem.gigatv.data.update.UpdateInfo
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class AppUpdatesTest {
    private val newer = UpdateInfo(33, "0.4.28", "https://example.org/GigaTV.apk")

    @Test fun returningFromBackgroundCanDiscoverAnUpdateInTheSameSession() = runBlocking {
        var count = 0
        val updates = AppUpdates(this, {
            Result.success(if (++count == 1) null else newer)
        }, { error("Скачивание без подтверждения") })

        updates.requestCheck(manually = false)
        yield()
        assertNull(updates.available)
        assertNull(updates.report)
        updates.requestCheck(manually = false)
        yield()
        assertEquals(newer, updates.available)
        assertEquals(2, count)
    }

    @Test fun clickingDuringStartupSharesOneRequestAndReportsCurrentVersion() = runBlocking {
        val response = CompletableDeferred<UpdateInfo?>()
        var calls = 0
        val updates = AppUpdates(this, {
            calls++
            Result.success(response.await())
        }, { error("Скачивание без подтверждения") })

        updates.requestCheck(manually = false)
        yield()
        assertFalse(updates.checkingManually)
        repeat(3) { updates.requestCheck(manually = true) }
        assertTrue(updates.checkingManually)
        response.complete(null)
        yield()
        assertFalse(updates.checkingManually)
        assertEquals(1, calls)
        assertTrue(updates.report.orEmpty().contains(BuildConfig.VERSION_NAME))
    }

    @Test fun laterSuppressesOnlyThisVersionAndManualCheckCanStillShowIt() = runBlocking {
        var version = newer
        val updates = AppUpdates(this, { Result.success(version) }, { error("Нажато «Позже»") })
        updates.requestCheck(manually = false)
        yield()
        updates.dismiss()
        updates.requestCheck(manually = false)
        yield()
        assertNull(updates.available)
        updates.requestCheck(manually = true)
        yield()
        assertEquals(newer, updates.available)
        updates.dismiss()
        version = newer.copy(versionCode = 34)
        updates.requestCheck(manually = false)
        yield()
        assertEquals(version, updates.available)
    }

    @Test fun confirmationDownloadsOnceAndShowsAnErrorWithoutLosingRetry() = runBlocking {
        var downloads = 0
        var checks = 0
        val updates = AppUpdates(this, {
            checks++
            Result.success(newer)
        }, {
            downloads++
            assertEquals(newer, it)
            Result.failure(IllegalStateException("Ошибка подписи"))
        })
        updates.requestCheck(manually = true)
        yield()
        assertEquals(0, downloads)
        updates.install()
        updates.install()
        updates.requestCheck(manually = true)
        assertTrue(updates.downloading)
        yield()
        assertFalse(updates.downloading)
        assertEquals(1, downloads)
        assertEquals(1, checks)
        assertTrue(updates.report.orEmpty().contains("Ошибка подписи"))
        updates.requestCheck(manually = true)
        yield()
        assertEquals(newer, updates.available)
    }

    @Test fun backgroundErrorsStayQuietAndManualErrorsAreVisible() = runBlocking {
        val updates = AppUpdates(this, { Result.failure(IOException("private url")) }, { Result.success(Unit) })
        updates.requestCheck(manually = false)
        yield()
        assertNull(updates.report)
        updates.requestCheck(manually = true)
        yield()
        assertTrue(updates.report.orEmpty().contains("интернет"))
        assertFalse(updates.report.orEmpty().contains("private url"))
        assertFalse(updates.checkingManually)
    }

    @Test fun changingSourceCancelsOldCheckAndAllowsImmediateRetry() = runBlocking {
        val response = CompletableDeferred<UpdateInfo?>()
        var calls = 0
        val updates = AppUpdates(this, {
            if (++calls == 1) Result.success(response.await()) else Result.success(null)
        }, { Result.success(Unit) })
        updates.requestCheck(manually = true)
        yield()
        updates.sourceChanged()
        updates.requestCheck(manually = true)
        response.complete(newer)
        yield()
        assertNull(updates.available)
        assertEquals(2, calls)
        assertTrue(updates.report.orEmpty().contains(BuildConfig.VERSION_NAME))
    }
}
