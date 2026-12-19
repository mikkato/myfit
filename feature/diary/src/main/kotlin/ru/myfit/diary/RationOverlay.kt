package ru.myfit.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import ru.myfit.model.FoodEntry
import ru.myfit.model.MealType
import ru.myfit.nutrition.DayTotals
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/**
 * Оверлей «Дневной рацион» (поправки владельца 17.12): список записей дня
 * по группам приёмов пищи (имя, граммы, ккал) + итог дня. Тап по строке —
 * построчный ввод граммов (OutlinedTextField + «Сохранить»/«Отмена»);
 * пропорциональный пересчёт КБЖУ и запись в БД — на родителе (:app),
 * здесь только колбэки. Удаление — TextButton «Удалить» (глифа trash в
 * MfGlyphs нет — текстовая альтернатива разрешена правкой). Пустой день —
 * «Записей за день нет» (пустое состояние, без выдуманных нулей).
 */
@Composable
fun RationOverlay(
    dayEntries: List<FoodEntry>,
    totals: DayTotals?,
    onEditGrams: (id: Long, newGrams: Int) -> Unit,
    onDelete: (id: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        if (dayEntries.isEmpty()) {
            // Пустое состояние (честно: не «0 ккал», а «нет записей»).
            // Аудит-рой 17.12: hero-глиф 64dp + центр, как MfEmptyState (§1.8).
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = MfSpace.s8),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ru.myfit.ui.MfGlyph(
                    glyph = ru.myfit.ui.MfGlyph.plate,
                    desc = "Пусто",
                    size = ru.myfit.ui.MfIcon.heroEmpty,
                    tint = Color(palette.onSurfaceVariant),
                )
                Spacer(Modifier.height(MfSpace.s3))
                Text(
                    "Записей за день нет",
                    style = MfText.bodyMedium,
                    color = Color(palette.onSurfaceVariant),
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            // Итог дня (если вызывающий поднял агрегат).
            if (totals != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        // Рой 19.12: внутри оверлея glassCard — no-op (LocalMfInOverlay,
                        // аудит 14.12), поэтому строкам нужна явная подложка,
                        // иначе записи сливаются с фоном листа без разделителей.
                        .background(Color(palette.surfaceContainer), MfRadius.shapeMd)
                        .padding(MfSpace.s4),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Итого за день", style = MfText.titleMedium)
                        Text(
                            "Б ${DiaryScreenLogic.formatIntRu(totals.proteinG.toInt())} г · " +
                                "Ж ${DiaryScreenLogic.formatIntRu(totals.fatG.toInt())} г · " +
                                "У ${DiaryScreenLogic.formatIntRu(totals.carbG.toInt())} г",
                            style = MfText.bodySmall,
                            color = Color(palette.onSurfaceVariant),
                        )
                    }
                    Text(
                        "${DiaryScreenLogic.formatIntRu(totals.kcal.toInt())}" +
                            "${DiaryScreenLogic.NBSP}ккал",
                        style = MfText.numberTable,
                    )
                }
            }
            // Группировка по замороженному порядку приёмов пищи (Enums.kt).
            MealType.entries.forEach { meal ->
                val rows = dayEntries.filter { it.mealType == meal }
                if (rows.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(MfSpace.s1)) {
                        Text(meal.labelRu, style = MfText.titleMedium)
                        rows.forEach { entry ->
                            val id = entry.id
                            if (id != null) {
                                RationEntryRow(
                                    entry = entry,
                                    onEditGrams = { g -> onEditGrams(id, g) },
                                    onDelete = { onDelete(id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Строка записи: имя + «г · ккал» + «Удалить»; тап по строке разворачивает
 * построчный редактор граммов (локальный remember-стейт, цифровое поле).
 */
@Composable
private fun RationEntryRow(
    entry: FoodEntry,
    onEditGrams: (Int) -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalMfPalette.current
    var editing by remember(entry.id) { mutableStateOf(false) }
    var text by remember(entry.id) {
        mutableStateOf(entry.grams.toInt().toString())
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // Рой 19.12: glassCard в оверлее — no-op; строкам записей нужна
            // непрозрачная подложка, иначе «каша» без разделения.
            .background(Color(palette.surfaceContainer), MfRadius.shapeMd)
            .padding(horizontal = MfSpace.s4, vertical = MfSpace.s2),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.rowEntryMin),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
        ) {
            Column(
                // Тап по строке — режим правки граммов (поправки 17.12).
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        text = entry.grams.toInt().toString()
                        editing = !editing
                    },
            ) {
                Text(
                    entry.productName,
                    style = MfText.titleSmall,
                    maxLines = 2,
                    // Рой 19.12: длинное имя — многоточие, а не рубка посреди слова.
                    overflow = TextOverflow.Ellipsis,
                )
                // Рой 19.12: граммы слева, ккал у правого края — колонка чисел
                // вместо «лесенки»; табельные цифры (принцип 10/FD-8) + NBSP.
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "${DiaryScreenLogic.formatIntRu(entry.grams.toInt())}" +
                            "${DiaryScreenLogic.NBSP}г",
                        style = MfText.numberSmall,
                        color = Color(palette.onSurfaceVariant),
                        maxLines = 1,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${DiaryScreenLogic.formatIntRu(entry.kcal.toInt())}" +
                            "${DiaryScreenLogic.NBSP}ккал",
                        style = MfText.numberSmall,
                        color = Color(palette.onSurfaceVariant),
                        maxLines = 1,
                    )
                }
            }
            // Рой 19.12: явный аффорданс правки (тап по строке тоже работает).
            TextButton(
                onClick = {
                    text = entry.grams.toInt().toString()
                    editing = !editing
                },
                modifier = Modifier.heightIn(min = MfSize.btnHit),
            ) {
                Text("Изменить", color = Color(palette.primary))
            }
            TextButton(
                onClick = onDelete,
                modifier = Modifier.heightIn(min = MfSize.btnHit),
            ) {
                Text("Удалить", color = Color(palette.kcalOver))
            }
        }
        if (editing) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.filter(Char::isDigit).take(5) },
                label = { Text("Граммы") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MfSize.hitMin),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = { editing = false },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("Отмена") }
                TextButton(
                    onClick = {
                        val g = text.toIntOrNull()
                        if (g != null && g > 0) {
                            onEditGrams(g)
                            editing = false
                        }
                    },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("Сохранить") }
            }
            Spacer(Modifier.height(MfSpace.s1))
        }
    }
}
