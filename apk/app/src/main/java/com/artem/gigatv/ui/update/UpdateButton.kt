package com.artem.gigatv.ui.update

import androidx.compose.runtime.Composable
import androidx.tv.material3.Text
import com.artem.gigatv.ui.components.AppButton

@Composable
internal fun UpdateButton(updates: AppUpdates) {
    // Оставляем кнопку в фокусе пульта, повторные нажатия объединяет AppUpdates.
    AppButton(onClick = { updates.requestCheck(manually = true) }) {
        Text(when {
            updates.downloading -> "Скачиваем обновление…"
            updates.checkingManually -> "Проверяем обновление…"
            else -> "Проверить обновление"
        })
    }
}
