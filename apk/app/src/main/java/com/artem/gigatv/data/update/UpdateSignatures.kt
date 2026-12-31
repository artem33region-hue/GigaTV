package com.artem.gigatv.data.update

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build

// В ряде версий Android (включая 9 и 10) getPackageArchiveInfo собирает
// сертификаты APK только с GET_SIGNATURES, даже если запрошен SigningInfo.
@Suppress("DEPRECATION")
internal fun updateSignatureFlags(sdk: Int): Int =
    if (sdk >= Build.VERSION_CODES.P) {
        PackageManager.GET_SIGNATURES or PackageManager.GET_SIGNING_CERTIFICATES
    } else PackageManager.GET_SIGNATURES

internal data class UpdateSigners(val current: Set<String>, val history: Set<String>)

private fun Array<out Signature>?.certificates(): List<String> =
    orEmpty().map { it.toCharsString().ifEmpty { return emptyList() } }

@Suppress("DEPRECATION")
internal fun PackageInfo.updateSigners(): UpdateSigners {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val info = signingInfo
        return resolveSigners(
            current = info?.apkContentsSigners.certificates(),
            history = info?.signingCertificateHistory.certificates(),
            legacy = signatures.certificates()
        )
    }
    return UpdateSigners(signatures.certificates().toSet(), emptySet())
}

internal fun resolveSigners(
    current: List<String>,
    history: List<String>,
    legacy: List<String>
): UpdateSigners {
    // Последний сертификат в истории ротации является действующим.
    // Старый API может вернуть самый первый ключ, поэтому его данные
    // используем только при полном отсутствии сведений в SigningInfo.
    val active = current.ifEmpty { history.takeLast(1) }.ifEmpty { legacy }.toSet()
    val lineage = if (active.size == 1 && history.lastOrNull() == active.single()) {
        history.toSet()
    } else emptySet()
    return UpdateSigners(active, lineage)
}

internal fun validateUpdateSigners(installed: UpdateSigners, update: UpdateSigners) {
    check(installed.current.isNotEmpty()) { "Не удалось прочитать подпись установленной GigaTV" }
    check(update.current.isNotEmpty()) { "Не удалось прочитать подпись скачанного APK" }
    // Несколько подписантов должны совпасть полностью. При смене одного
    // ключа Android должен подтвердить его в истории именно нового APK.
    val rotated = installed.current.size == 1 && update.current.size == 1 &&
        installed.current.single() in update.history
    check(installed.current == update.current || rotated) { "APK подписан другим ключом" }
}
