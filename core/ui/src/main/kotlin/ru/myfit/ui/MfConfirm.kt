package ru.myfit.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * Подтверждение (порт-шаблон MaConfirm, ТЗ §3.2): единообразный диалог
 * «опасного» действия с русскоязычными кнопками по умолчанию.
 */
@Composable
fun MfConfirm(
    title: String,
    message: String,
    confirmLabel: String = "Подтвердить",
    dismissLabel: String = "Отмена",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MfText.titleLarge) },
        text = { Text(message, style = MfText.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(dismissLabel) }
        },
    )
}
