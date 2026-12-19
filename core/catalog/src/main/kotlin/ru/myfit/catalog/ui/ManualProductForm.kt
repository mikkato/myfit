package ru.myfit.catalog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/**
 * Ручная карточка товара (ветка MISS «Вручную», ТЗ §5.3.4): имя + КБЖУ,
 * запись в user_products через [onSave]. Ошибки — только по-русски.
 */
@Composable
fun ManualProductForm(
    onSave: (name: String, kcal: Double, protein: Double, fat: Double, carb: Double) -> Boolean,
    // Правка 19.12: название из name-only справочника (barcode-list.ru) —
    // поле предзаполнено, пользователю остаётся указать калорийность.
    initialName: String = "",
    initialNameSource: String? = null,
    modifier: Modifier = Modifier,
) {
    var name by remember { mutableStateOf(initialName) }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    var carb by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Text("Новый товар вручную", style = MfText.titleLarge)
        if (initialName.isNotBlank() && initialNameSource != null) {
            // Честная плашка: название найдено в справочнике, КБЖУ там нет —
            // их пользователь указывает по этикетке.
            ru.myfit.ui.MfWarnPlate(
                "Название найдено в $initialNameSource — добавьте калорийность " +
                    "и БЖУ с упаковки.",
            )
        }
        OutlinedTextField(
            value = name, onValueChange = { name = it }, label = { Text("Название") },
            singleLine = true, modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.inputHit),
        )
        OutlinedTextField(
            value = kcal, onValueChange = { kcal = it },
            label = { Text("Ккал на 100 г") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.inputHit),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
            OutlinedTextField(
                value = protein, onValueChange = { protein = it }, label = { Text("Б") },
                singleLine = true, modifier = Modifier.weight(1f).heightIn(min = MfSize.inputHit),
            )
            OutlinedTextField(
                value = fat, onValueChange = { fat = it }, label = { Text("Ж") },
                singleLine = true, modifier = Modifier.weight(1f).heightIn(min = MfSize.inputHit),
            )
            OutlinedTextField(
                value = carb, onValueChange = { carb = it }, label = { Text("У") },
                singleLine = true, modifier = Modifier.weight(1f).heightIn(min = MfSize.inputHit),
            )
        }
        // Аудит 14.12 (волна 2): ошибка — плашкой (общий MfWarnPlate ERROR).
        error?.let {
            ru.myfit.ui.MfWarnPlate(it, kind = ru.myfit.ui.MfPlateKind.ERROR)
        }
        Spacer(Modifier.height(MfSpace.s2))
        Button(
            onClick = {
                val k = kcal.replace(',', '.').toDoubleOrNull()
                val p = protein.replace(',', '.').toDoubleOrNull() ?: 0.0
                val f = fat.replace(',', '.').toDoubleOrNull() ?: 0.0
                val u = carb.replace(',', '.').toDoubleOrNull() ?: 0.0
                error = when {
                    name.isBlank() -> "Укажите название товара"
                    k == null || k <= 0.0 -> "Калорийность должна быть числом больше нуля"
                    else -> {
                        if (onSave(name, k, p, f, u)) null
                        else "Не удалось сохранить товар"
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.btnLargeHit),
        ) { Text("Сохранить товар") }
    }
}
