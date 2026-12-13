package ru.myfit.diary

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import ru.myfit.nutrition.WeightTrend
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/**
 * Диалог «Взвеситься» (ТЗ §3.2 A-M4): поле кг (0,1–300, запятая или точка),
 * «Сохранить»/«Отмена». Валидация — чистым [WeightTrend.parseKg], русская
 * ошибка под полем до записи (сырое исключение не показывается).
 * [onSave] возвращает false при отказе записи (например, вес вне CHECK-
 * диапазона схемы 20–400 кг) — диалог остаётся открытым с русской ошибкой.
 */
@Composable
fun WeighInDialog(
    initialKg: Double?,
    onDismiss: () -> Unit,
    onSave: (Double) -> Boolean,
) {
    var text by rememberSaveable {
        mutableStateOf(initialKg?.let { it.toString().replace('.', ',') } ?: "")
    }
    var showError by rememberSaveable { mutableStateOf(false) }
    var saveError by rememberSaveable { mutableStateOf(false) }
    val palette = LocalMfPalette.current
    val errorShown = showError || saveError
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Взвеситься", style = MfText.titleLarge) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        showError = false
                        saveError = false
                    },
                    label = { Text("Вес, кг") },
                    singleLine = true,
                    isError = errorShown,
                    supportingText = { Text("От 0,1 до 300 кг", style = MfText.bodySmall) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MfSize.inputVisual),
                )
                if (errorShown) {
                    Text(
                        if (saveError) "Не удалось сохранить запись веса"
                        else "Введите вес числом от 0,1 до 300 кг",
                        style = MfText.bodySmall,
                        color = Color(palette.bannerErrText),
                        modifier = Modifier.padding(top = MfSpace.s1),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val kg = WeightTrend.parseKg(text)
                when {
                    kg == null -> showError = true
                    !onSave(kg) -> saveError = true
                }
            }) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
