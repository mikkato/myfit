package ru.myfit.diary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import ru.myfit.model.MealType
import ru.myfit.ui.FormSection
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfPillChip
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate

/**
 * Sheet коррекции распознанных КБЖУ (ТЗ §5.4 п.4, обязателен по ТЗ): все
 * поля редактируемы и предзаполнены, строка «проверьте цифры» показывается
 * ВСЕГДА (confidence LLM некалиброван), гейт-предупреждения парсера —
 * [MfWarnPlate], подсвеченные гейтами поля — «проверьте цифру» под полем.
 * «Добавить в дневник» = выбор типа приёма ([MfPillChip]) + граммы; запись
 * делает РОДИТЕЛЬ через DiaryRepository (sheet отдаёт готовый
 * [LabelCorrection] колбэком, к БД не лезет).
 *
 * Родительская проводка: маппит `ru.myfit.scanner.LabelCaptureResult` →
 * [LabelCorrectionDraft] (diary не зависит от feature:scanner), открывает
 * sheet (ModalBottomSheet рисует вызывающий — паттерн AnalogsSheet), по
 * [onAdd] считает ккал/БЖУ пропорцией от per100 и зовёт DiaryRepository.add.
 */

/** Предзаполнение формы из распознанного кадра (значения на 100 г). */
data class LabelCorrectionDraft(
    val name: String = "",
    val brand: String = "",
    val servingSizeG: Double? = null,
    val kcalPer100g: Double? = null,
    val proteinG: Double? = null,
    val fatG: Double? = null,
    val carbG: Double? = null,
    val sugarsG: Double? = null,
    val saturatedFatG: Double? = null,
    val confidence: Double? = null,
    /** Поля, помеченные гейтами (§5.4 C-4): подсветка «не распознано — заполните». */
    val suspectFields: Set<String> = emptySet(),
    /** Поднявшиеся гейт-предупреждения парсера (канон-тексты LabelVision). */
    val gateWarningsRu: List<String> = emptyList(),
    /** Сырой JSON LLM — уходит родителю в аудит-запись без изменений. */
    val rawJson: String = "",
)

/** Итог подтверждения формы (значения на 100 г + что едим и сколько). */
data class LabelCorrection(
    val name: String,
    val brand: String?,
    val kcalPer100g: Double,
    val proteinG: Double,
    val fatG: Double,
    val carbG: Double,
    val sugarsG: Double?,
    val saturatedFatG: Double?,
    val grams: Double,
    val mealType: MealType,
    val rawJson: String,
)

/** Имена suspect-полей формы (сверка со String-именами LabelVision.LabelField). */
object LabelFieldId {
    const val NAME = "NAME"
    const val BRAND = "BRAND"
    const val SERVING_G = "SERVING_G"
    const val KCAL_100G = "KCAL_100G"
    const val PROTEIN_G = "PROTEIN_G"
    const val FAT_G = "FAT_G"
    const val CARBS_G = "CARBS_G"
    const val SUGARS_G = "SUGARS_G"
    const val SATURATED_G = "SATURATED_G"
}

/** Строка «проверьте цифры» — показывается ВСЕГДА (§5.4 п.4, C-3). */
const val LABEL_CHECK_DIGITS_RU = "Проверьте цифры: распознавание может ошибаться"

/** Подпись подсвеченного гейтом поля под ним (§5.4 п.3). */
const val LABEL_SUSPECT_FIELD_RU = "Не распознано или сомнительно — заполните и проверьте цифру"

/** Русский текст ошибки пустого названия/ккал (валидация до записи). */
const val LABEL_KCAL_REQUIRED_RU = "Укажите калорийность на 100 г — без неё запись невозможна"
const val LABEL_NAME_REQUIRED_RU = "Укажите название продукта"

/** Валидация граммов: (0, 5000] (§5.4 serving-гейт переиспользуется для порции). */
const val LABEL_GRAMS_RANGE_RU = "Граммы должны быть от 1 до 5000"

/**
 * Валидация подтверждённой формы (чистая, хост-тестуется): имя и ккал
 * обязательны, грамм ∈ (0, 5000]; null — форма корректна, иначе русская
 * ошибка (первая по важности).
 */
fun validateLabelCorrection(
    name: String,
    kcalPer100g: Double?,
    grams: Double?,
): String? = when {
    name.isBlank() -> LABEL_NAME_REQUIRED_RU
    kcalPer100g == null || kcalPer100g <= 0.0 -> LABEL_KCAL_REQUIRED_RU
    grams == null || grams <= 0.0 || grams > 5000.0 -> LABEL_GRAMS_RANGE_RU
    else -> null
}

/** Разбор числа из поля формы: запятая/точка, мусор → null. */
fun parseLabelNumber(text: String): Double? {
    val normalized = text.trim().replace(',', '.')
    if (normalized.isEmpty()) return null
    normalized.toDoubleOrNull()?.let { return if (!it.isNaN() && !it.isInfinite()) it else null }
    val match = Regex("^-?\\d+(?:\\.\\d+)?$").find(normalized) ?: return null
    return match.value.toDoubleOrNull()
}

/**
 * Sheet «Коррекция этикетки» (вкладывается в ModalBottomSheet вызывающим —
 * тот же стиль, что AnalogsSheet/WeighInDialog: FormSection-стекло, русские
 * подписи, хиты ≥ MfSize.hitMin). [onAdd] вызывается только после
 * успешной валидации.
 */
@Composable
fun LabelCorrectionSheet(
    draft: LabelCorrectionDraft,
    defaultMealType: MealType,
    onDismiss: () -> Unit,
    onRetake: (() -> Unit)? = null,
    onAdd: (LabelCorrection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current

    var name by remember { mutableStateOf(draft.name) }
    var brand by remember { mutableStateOf(draft.brand) }
    var kcal by remember { mutableStateOf(formatLabelNumber(draft.kcalPer100g)) }
    var protein by remember { mutableStateOf(formatLabelNumber(draft.proteinG)) }
    var fat by remember { mutableStateOf(formatLabelNumber(draft.fatG)) }
    var carb by remember { mutableStateOf(formatLabelNumber(draft.carbG)) }
    var sugars by remember { mutableStateOf(formatLabelNumber(draft.sugarsG)) }
    var saturated by remember { mutableStateOf(formatLabelNumber(draft.saturatedFatG)) }
    var grams by remember {
        mutableStateOf(formatLabelNumber(draft.servingSizeG ?: DEFAULT_GRAMS_RU))
    }
    var mealType by remember { mutableStateOf(defaultMealType) }
    var formError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = MfSpace.s4)
            .padding(bottom = MfSpace.s6),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        Text("Распознано с этикетки — проверьте", style = MfText.titleMedium)

        // §5.4 п.4 (C-3): строка «проверьте цифры» показывается ВСЕГДА.
        MfWarnPlate(LABEL_CHECK_DIGITS_RU)

        draft.gateWarningsRu.forEach { warning ->
            MfWarnPlate(warning)
        }
        if (draft.confidence != null && draft.confidence < CONFIDENCE_HINT_THRESHOLD_RU) {
            Text(
                "Уверенность распознавания низкая — пустые поля заполните вручную",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }

        FormSection(title = "Продукт") {
            LabelField(
                label = "Название",
                value = name,
                onValue = { name = it; formError = null },
                suspect = LabelFieldId.NAME in draft.suspectFields,
                singleLine = true,
            )
            LabelField(
                label = "Бренд",
                value = brand,
                onValue = { brand = it },
                suspect = LabelFieldId.BRAND in draft.suspectFields,
                singleLine = true,
            )
        }

        FormSection(title = "Пищевая ценность на 100 г") {
            LabelField(
                label = "Ккал",
                value = kcal,
                onValue = { kcal = it; formError = null },
                suspect = LabelFieldId.KCAL_100G in draft.suspectFields,
                numeric = true,
            )
            LabelField(
                label = "Белки, г",
                value = protein,
                onValue = { protein = it },
                suspect = LabelFieldId.PROTEIN_G in draft.suspectFields,
                numeric = true,
            )
            LabelField(
                label = "Жиры, г",
                value = fat,
                onValue = { fat = it },
                suspect = LabelFieldId.FAT_G in draft.suspectFields,
                numeric = true,
            )
            LabelField(
                label = "Углеводы, г",
                value = carb,
                onValue = { carb = it },
                suspect = LabelFieldId.CARBS_G in draft.suspectFields,
                numeric = true,
            )
            LabelField(
                label = "Сахара, г",
                value = sugars,
                onValue = { sugars = it },
                suspect = LabelFieldId.SUGARS_G in draft.suspectFields,
                numeric = true,
            )
            LabelField(
                label = "Насыщенные жиры, г",
                value = saturated,
                onValue = { saturated = it },
                suspect = LabelFieldId.SATURATED_G in draft.suspectFields,
                numeric = true,
            )
        }

        FormSection(title = "Приём пищи") {
            Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
                MealType.entries.forEach { type ->
                    MfPillChip(
                        label = type.labelRu,
                        selected = mealType == type,
                        onClick = { mealType = type },
                    )
                }
            }
            LabelField(
                label = "Граммы",
                value = grams,
                onValue = { grams = it; formError = null },
                suspect = false,
                numeric = true,
            )
        }

        formError?.let { message ->
            MfWarnPlate(message, kind = ru.myfit.ui.MfPlateKind.ERROR)
        }

        Button(
            onClick = {
                val kcalValue = parseLabelNumber(kcal)
                val gramsValue = parseLabelNumber(grams)
                val error = validateLabelCorrection(name, kcalValue, gramsValue)
                if (error != null) {
                    formError = error
                } else {
                    onAdd(
                        LabelCorrection(
                            name = name.trim(),
                            brand = brand.trim().takeIf { it.isNotEmpty() },
                            kcalPer100g = kcalValue!!,
                            proteinG = parseLabelNumber(protein) ?: 0.0,
                            fatG = parseLabelNumber(fat) ?: 0.0,
                            carbG = parseLabelNumber(carb) ?: 0.0,
                            sugarsG = parseLabelNumber(sugars),
                            saturatedFatG = parseLabelNumber(saturated),
                            grams = gramsValue!!,
                            mealType = mealType,
                            rawJson = draft.rawJson,
                        ),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.btnLargeHit),
        ) { Text("Добавить в дневник") }

        if (onRetake != null) {
            TextButton(
                onClick = onRetake,
                modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.hitMin),
            ) { Text("Переснять") }
        }
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.hitMin),
        ) { Text("Отмена") }
    }
}

/** Порог чипа уверенности — только UI-подсказка (зеркало LabelVision). */
private const val CONFIDENCE_HINT_THRESHOLD_RU = 0.7

/** Граммовка по умолчанию, когда порция на этикетке не указана. */
private const val DEFAULT_GRAMS_RU = 100.0

@Composable
private fun LabelField(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    suspect: Boolean,
    numeric: Boolean = false,
    singleLine: Boolean = true,
) {
    val palette = LocalMfPalette.current
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label) },
        singleLine = singleLine,
        isError = suspect,
        keyboardOptions = if (numeric) {
            KeyboardOptions(keyboardType = KeyboardType.Decimal)
        } else {
            KeyboardOptions.Default
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.hitMin),
    )
    if (suspect) {
        Text(
            LABEL_SUSPECT_FIELD_RU,
            style = MfText.bodySmall,
            color = Color(palette.bannerWarnText),
        )
    }
}

/** Формат предзаполнения: целые без хвоста, дробные до tenths (121 / 17.2). */
internal fun formatLabelNumber(value: Double?): String {
    if (value == null) return ""
    if (value == value.toLong().toDouble()) return value.toLong().toString()
    val rounded = (value * 10.0).let { kotlin.math.round(it) } / 10.0
    return if (rounded == rounded.toLong().toDouble()) {
        rounded.toLong().toString()
    } else {
        rounded.toString().replace('.', ',')
    }
}
