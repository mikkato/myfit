package ru.myfit.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.OutlinedButton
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
import ru.myfit.model.BfSource
import ru.myfit.nutrition.BmiClass
import ru.myfit.nutrition.BodyAssess
import ru.myfit.ui.FormSection
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate

/**
 * Секция «Визуальная оценка тела» (ТЗ §5.5 v1.1 усечена: класс ИМТ + диапазон
 * % жира; face/somatype/окружности по фото вырезаны cut-листом) — живёт в
 * конце скролла «Веса» (слот [WeightScreen.tailSection]).
 *
 * Контракт чистый, как у AiBudgetScreen: секция не знает про БД, файлы и сеть.
 * Родитель даёт uri фото (пикер/съёмка — его зона, files/body_photos — его
 * записи), вызывает vision-эндпоинт с [BodyAssess.systemPrompt]/
 * [BodyAssess.jsonModeFields] и приносит разбор [BodyAssess.parseAssessOutcome].
 * Гейты здесь: возраст (<16 — секция скрыта), vision-способность (подпись
 * «нужна vision-модель в Настройки»), C-5 отказ, C-1 применение (ручное >
 * оценка — подтверждение «перезаписать»).
 */
@Composable
fun BodyAssessSection(
    heightCm: Double?,
    weightKg: Double?,
    ageYears: Int?,
    /** capabilities.vision подтверждена probe'ом (гейт §5.4 п.2 / §5.5). */
    visionAvailable: Boolean,
    /** uri кадра по виду (отсутствующий ключ / null — слот пуст). */
    photoUris: Map<BodyAssess.PhotoKind, String>,
    /** Идёт запрос к vision-эндпоинту. */
    assessing: Boolean,
    /** Последний исход разбора (null — оценки ещё не было). */
    outcome: BodyAssess.AssessOutcome?,
    /** profiles.body_fat_pct / bf_source — для дельта-логики применения (C-1). */
    existingBfPct: Double?,
    existingBfSource: BfSource,
    onPickPhoto: (BodyAssess.PhotoKind) -> Unit,
    onDeletePhoto: (BodyAssess.PhotoKind) -> Unit,
    onAssess: () -> Unit,
    /**
     * «Применить к профилю»: midpoint диапазона + флаг подтверждения
     * перезаписи ручного значения (повторный тап по той же кнопке).
     */
    onApplyBf: (bfPctMidpoint: Double, confirmedOverwrite: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Возраст-гейт (§5.5): раздел скрыт целиком, не задизейблен.
    if (ageYears != null && !BodyAssess.assessSectionVisibleForAge(ageYears)) return

    val palette = LocalMfPalette.current
    var overwriteConfirmed by remember(outcome) { mutableStateOf(false) }

    FormSection(title = "Визуальная оценка", modifier = modifier) {
        Text(BodyAssess.DISCLAIMER_RU, style = MfText.bodySmall, color = Color(palette.onSurfaceVariant))

        if (!visionAvailable) {
            MfWarnPlate(
                "Оценка доступна только с vision-моделью — выберите модель с поддержкой фото в Настройках",
                kind = MfPlateKind.WARN,
            )
        }

        // Два слота кадров (порядок заморожен ТЗ: front → back, каждый опционален).
        BodyAssess.PhotoKind.entries.forEach { kind ->
            PhotoSlot(
                kind = kind,
                hasPhoto = photoUris[kind] != null,
                enabled = visionAvailable,
                onPick = { onPickPhoto(kind) },
                onDelete = { onDeletePhoto(kind) },
            )
        }

        val hasAnyPhoto = BodyAssess.PhotoKind.entries.any { photoUris[it] != null }
        OutlinedButton(
            onClick = onAssess,
            enabled = visionAvailable && hasAnyPhoto && !assessing,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.hitMin),
        ) {
            Text(if (assessing) "Оцениваю…" else "Оценить по фото", style = MfText.labelLarge)
        }

        // ── Результат ────────────────────────────────────────────────────────
        when (outcome) {
            is BodyAssess.AssessOutcome.Refused ->
                MfWarnPlate(outcome.reasonRu, kind = MfPlateKind.ERROR)

            is BodyAssess.AssessOutcome.Unparsable ->
                MfWarnPlate(outcome.reasonRu, kind = MfPlateKind.ERROR)

            is BodyAssess.AssessOutcome.Success -> {
                val a = outcome.assessment
                a.warnings.forEach { w ->
                    Text(w, style = MfText.bodySmall, color = Color(palette.onSurfaceVariant))
                }
                // ИМТ — детерминированно из роста/веса (шкала ВОЗ); класс модели
                // — только когда своих данных нет (ручной ввод точнее оценки).
                val localClass = if (weightKg != null && heightCm != null &&
                    weightKg > 0 && heightCm > 0
                ) {
                    BodyAssess.bmiClass(weightKg, heightCm)
                } else {
                    null
                }
                val shownClass = localClass ?: a.bmiClass
                if (shownClass != null && weightKg != null && heightCm != null) {
                    Text(
                        "ИМТ ${BodyAssessLogic.fmt1(BodyAssess.bmi(weightKg, heightCm))} — ${BodyAssessLogic.bmiClassLabelRu(shownClass)}",
                        style = MfText.bodyLarge,
                    )
                } else if (shownClass != null) {
                    Text("Класс ИМТ по оценке: ${BodyAssessLogic.bmiClassLabelRu(shownClass)}", style = MfText.bodyLarge)
                }
                if (shownClass == BmiClass.UNDER) {
                    MfWarnPlate(
                        "Нижняя граница ИМТ — обратитесь к специалисту. " +
                            "Телефон доверия ${BodyAssess.HELPLINE_RU}",
                        kind = MfPlateKind.WARN,
                    )
                }
                a.bf?.let { bf ->
                    Text(
                        "Оценка % жира: ${BodyAssessLogic.fmt1(bf.rangeLow)}–${BodyAssessLogic.fmt1(bf.rangeHigh)} " +
                            "(+-${BodyAssess.SPAN_EXPAND_PP.toInt()} п.п. локального запаса)",
                        style = MfText.bodyLarge,
                    )
                    Text(
                        "Оценка по фото — грубая подсказка с ошибкой более 10 пунктов",
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                    val verdict = BodyAssess.bfApplyVerdict(existingBfPct, existingBfSource)
                    if (verdict == BodyAssess.BfApplyVerdict.NEEDS_OVERWRITE_CONFIRM &&
                        !overwriteConfirmed
                    ) {
                        MfWarnPlate(
                            "Процент жира уже заполнен вручную — ручное значение сильнее оценки",
                            kind = MfPlateKind.WARN,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val midpoint = (bf.rangeLow + bf.rangeHigh) / 2.0
                            if (verdict == BodyAssess.BfApplyVerdict.ALLOWED) {
                                onApplyBf(midpoint, false)
                            } else {
                                // Второй тап = подтверждение «перезаписать» (ТЗ §5.5).
                                if (overwriteConfirmed) {
                                    onApplyBf(midpoint, true)
                                } else {
                                    overwriteConfirmed = true
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MfSize.hitMin),
                    ) {
                        Text(
                            if (verdict == BodyAssess.BfApplyVerdict.NEEDS_OVERWRITE_CONFIRM &&
                                overwriteConfirmed
                            ) {
                                "Перезаписать вручную введённое значение"
                            } else {
                                "Применить к профилю"
                            },
                            style = MfText.labelLarge,
                        )
                    }
                }
            }

            null -> Unit
        }
    }
}

/** Одна карточка слота фото: глиф + статус + «Добавить фото» / «Удалить» (хит 48). */
@Composable
private fun PhotoSlot(
    kind: BodyAssess.PhotoKind,
    hasPhoto: Boolean,
    enabled: Boolean,
    onPick: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalMfPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MfSize.rowListMin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        MfGlyph(
            glyph = MfGlyph.camera,
            desc = "Фото тела ${kind.labelRu.lowercase()}",
            size = MfSize.tabIcon,
            tint = Color(palette.onSurfaceVariant),
        )
        Column(Modifier.weight(1f)) {
            Text(kind.labelRu, style = MfText.bodyLarge)
            Text(
                if (hasPhoto) "Фото добавлено" else "Фото не добавлено",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }
        if (hasPhoto) {
            TextButton(
                onClick = onDelete,
                enabled = enabled,
                modifier = Modifier.size(MfSize.hitMin),
            ) {
                Text("Удалить фото", style = MfText.labelLarge, color = Color(palette.onSurfaceVariant))
            }
        } else {
            OutlinedButton(
                onClick = onPick,
                enabled = enabled,
                modifier = Modifier.heightIn(min = MfSize.hitMin),
            ) {
                Text("Добавить фото", style = MfText.labelLarge)
            }
        }
    }
}
