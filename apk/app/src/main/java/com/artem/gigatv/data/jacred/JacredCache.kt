package com.artem.gigatv.data.jacred

import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class JacredQuery(val server: String, val title: String, val year: String, val series: Boolean)

/** Последние успешные ответы в отдельной папке cacheDir. Вызывать на Dispatchers.IO. */
internal class JacredCache(private val directory: File) {
    private companion object {
        const val MAX_BYTES = 2 * 1024 * 1024
        const val MAX_ENTRIES = 12
        val maxAge = TimeUnit.DAYS.toMillis(7)
        // Чтение, замена и очистка согласованы даже у двух экземпляров с общей папкой.
        val lock = Any()
    }

    private fun fileFor(query: JacredQuery): File {
        val key = MessageDigest.getInstance("SHA-256")
            .digest(Json.encodeToString(query).toByteArray()).joinToString("") { "%02x".format(it) }
        return File(directory, "$key.json")
    }

    private fun File.fresh() = length() in 1L..MAX_BYTES.toLong() &&
        System.currentTimeMillis() - lastModified() in 0L until maxAge

    private fun valid(releases: List<JacredTorrent>): Boolean {
        // Ссылка служит ключом элемента LazyColumn.
        val seen = HashSet<String>()
        return releases.isNotEmpty() && releases.all { it.magnet.isNotBlank() && seen.add(it.magnet) }
    }

    fun read(query: JacredQuery): List<JacredTorrent>? = synchronized(lock) {
        try {
            val file = fileFor(query)
            if (!file.isFile) return null
            val releases = if (file.fresh()) {
                try {
                    Json.decodeFromString<List<JacredTorrent>>(file.readText()).takeIf(::valid)
                } catch (_: IllegalArgumentException) { null }
            } else null
            if (releases == null) file.delete()
            releases
        } catch (_: Exception) { null }
    }

    fun write(query: JacredQuery, releases: List<JacredTorrent>) {
        if (!valid(releases)) return
        synchronized(lock) {
            try {
                val bytes = Json.encodeToString(releases).toByteArray()
                if (bytes.size > MAX_BYTES) return
                if (!directory.isDirectory && !directory.mkdirs()) return
                val target = fileFor(query)
                val pending = File(directory, "pending.tmp")
                try {
                    pending.writeBytes(bytes)
                    // На Android переименование в той же папке атомарно заменяет старый файл.
                    if (!pending.renameTo(target)) {
                        // Некоторые JVM (Windows) не заменяют существующий файл.
                        val backup = File(directory, "previous.tmp")
                        if (!target.renameTo(backup)) return
                        if (!pending.renameTo(target)) {
                            backup.renameTo(target)
                            return
                        }
                        backup.delete()
                    }
                } finally {
                    pending.delete()
                }
                val others = directory.listFiles().orEmpty()
                    .filter { it != target && it.isFile && it.extension == "json" }
                val (fresh, expired) = others.partition { it.fresh() }
                expired.forEach { it.delete() }
                fresh.sortedByDescending { it.lastModified() }.drop(MAX_ENTRIES - 1).forEach { it.delete() }
            } catch (_: Exception) {
                // Сбой записи кэша не должен превращать успешный поиск в ошибку.
            }
        }
    }
}
