package com.artem.gigatv.ui.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.artem.gigatv.BuildConfig
import com.artem.gigatv.data.update.UpdateInfo
import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

/** Общая проверка для главной, настроек и возврата приложения на экран. */
internal class AppUpdates(
    private val scope: CoroutineScope,
    private val check: suspend () -> Result<UpdateInfo?>,
    private val download: suspend (UpdateInfo) -> Result<Unit>
) {
    var available by mutableStateOf<UpdateInfo?>(null)
        private set
    var report by mutableStateOf<String?>(null)
        private set
    var downloading by mutableStateOf(false)
        private set
    var checkingManually by mutableStateOf(false)
        private set

    private var request: Job? = null
    private var dismissedVersion: Int? = null

    fun requestCheck(manually: Boolean) {
        if (downloading || available != null) return
        // Если пользователь нажал OK во время фонового запроса, покажем его результат.
        if (manually) checkingManually = true
        if (request != null) return
        report = null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = check()
                ensureActive()
                result.fold(
                    onSuccess = { info ->
                        if (info == null) {
                            if (checkingManually) report = "Установлена последняя версия GigaTV ${BuildConfig.VERSION_NAME}."
                        } else if (checkingManually || info.versionCode != dismissedVersion) {
                            available = info
                        }
                    },
                    onFailure = { error ->
                        if (checkingManually) report = "Не удалось проверить обновления. ${reason(error)}"
                    }
                )
            } finally {
                // После смены адреса уже мог начаться запрос к новому серверу.
                if (request === coroutineContext[Job]) {
                    request = null
                    checkingManually = false
                }
            }
        }
        request = job
        job.start()
    }

    fun sourceChanged() {
        request?.cancel()
        request = null
        checkingManually = false
        available = null
        dismissedVersion = null
        if (!downloading) report = null
    }

    fun dismiss() {
        dismissedVersion = available?.versionCode ?: return
        available = null
    }

    fun install() {
        val info = available ?: return
        dismiss()
        downloading = true
        report = "Скачиваем GigaTV ${info.versionName.ifBlank { info.versionCode.toString() }}…"
        scope.launch {
            try {
                report = download(info).fold(
                    onSuccess = { null },
                    onFailure = { "Не удалось обновить GigaTV. ${reason(it)}" }
                )
            } finally {
                downloading = false
            }
        }
    }

    private fun reason(error: Throwable): String = when (error) {
        is InterruptedIOException -> "Сервер не ответил вовремя. Повторите попытку."
        is IOException -> "Проверьте подключение к интернету."
        is SerializationException -> "Сервер вернул неверное описание версии."
        is IllegalStateException -> error.message ?: "Повторите попытку позже."
        else -> "Повторите попытку позже."
    }
}
