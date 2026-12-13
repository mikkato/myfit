package ru.myfit.reports.ui

import androidx.compose.foundation.background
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.reports.ReportRange
import ru.myfit.reports.ReportSpec
import ru.myfit.reports.ReportTypeId
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/**
 * Форма периода отчёта (§5.1 ReportPeriodSheet): пресеты «Неделя»/«Месяц» +
 * «Произвольный» (два поля ГГГГ-ММ-ДД, валидация [ReportsFormLogic] — без
 * DatePicker-библиотек), для `custom_range` — поле «Что анализировать» со
 * счётчиком и лимитом каталога. Кнопка «Создать отчёт» собирает [ReportSpec]
 * и отдаёт вызывающему; движок и генерация — за родителем.
 */
@Composable
fun ReportPeriodSheet(
    /** Тип из каталога, для которого открывается форма. */
    typeId: ReportTypeId,
    /** Сегодняшний ключ суток (сутки 04:00) — предзаполнение пресетов. */
    todayKey: String,
    /** Русская ошибка родителя (например «За этот период ещё нет данных…»); null — чисто. */
    formError: String? = null,
    /** Родитель занят генерацией — форма заблокирована. */
    busy: Boolean,
    /** Период выбран и валиден — родитель запускает генерацию. */
    onCreate: (ReportSpec) -> Unit,
    /** Отбой — возврат в каталог. */
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    var preset by rememberSaveable { mutableStateOf(PeriodPreset.WEEK) }
    var fromRaw by rememberSaveable { mutableStateOf(ReportsFormLogic.presetRange(PeriodPreset.WEEK, todayKey).fromDay) }
    var toRaw by rememberSaveable { mutableStateOf(todayKey) }
    var prompt by rememberSaveable { mutableStateOf("") }
    var localError by rememberSaveable { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        Text(typeId.title, style = MfText.titleLarge)
        Text(typeId.subtitle, style = MfText.bodyMedium, color = Color(palette.onSurfaceVariant))

        // Чипы-пресеты периода (хит chipHit 48, как чипы окна на «Весе»).
        Text("Период", style = MfText.titleMedium, modifier = Modifier.padding(top = MfSpace.s2))
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
            PresetChip("Неделя", selected = preset == PeriodPreset.WEEK, enabled = !busy) {
                preset = PeriodPreset.WEEK
                val r = ReportsFormLogic.presetRange(PeriodPreset.WEEK, todayKey)
                fromRaw = r.fromDay; toRaw = r.toDay; localError = null
            }
            PresetChip("Месяц", selected = preset == PeriodPreset.MONTH, enabled = !busy) {
                preset = PeriodPreset.MONTH
                val r = ReportsFormLogic.presetRange(PeriodPreset.MONTH, todayKey)
                fromRaw = r.fromDay; toRaw = r.toDay; localError = null
            }
            PresetChip(
                "Произвольный", selected = preset == PeriodPreset.CUSTOM, enabled = !busy,
            ) {
                preset = PeriodPreset.CUSTOM
                localError = null
            }
        }

        // Поля дат активны только в «Произвольном»; пресеты показываются как есть.
        if (preset == PeriodPreset.CUSTOM) {
            Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
                androidx.compose.material3.OutlinedTextField(
                    value = fromRaw,
                    onValueChange = { fromRaw = it; localError = null },
                    label = { Text("С (ГГГГ-ММ-ДД)") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = MfSize.hitMin),
                )
                androidx.compose.material3.OutlinedTextField(
                    value = toRaw,
                    onValueChange = { toRaw = it; localError = null },
                    label = { Text("По (ГГГГ-ММ-ДД)") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = MfSize.hitMin),
                )
            }
        } else {
            Text(
                "C ${fromRaw.trim()} по ${toRaw.trim()}",
                style = MfText.bodyMedium,
                color = Color(palette.onSurfaceVariant),
            )
        }

        if (typeId == ReportTypeId.CUSTOM_RANGE) {
            Text(
                "Что анализировать",
                style = MfText.titleMedium,
                modifier = Modifier.padding(top = MfSpace.s2),
            )
            androidx.compose.material3.OutlinedTextField(
                value = prompt,
                onValueChange = {
                    prompt = it.take(ru.myfit.reports.ReportCatalog.MAX_CUSTOM_PROMPT_CHARS)
                    localError = null
                },
                label = { Text("Например: разбери мои ужины за две недели") },
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MfSize.inputVisual),
            )
            Text(
                "${prompt.length}/${ru.myfit.reports.ReportCatalog.MAX_CUSTOM_PROMPT_CHARS}",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }

        val error = localError ?: formError
        if (error != null) {
            Text(
                error,
                style = MfText.bodyMedium,
                color = Color(palette.bannerErrText),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(palette.bannerErrBg), MfRadius.shapeSm)
                    .padding(MfSpace.s3),
            )
        }

        Button(
            onClick = {
                val periodErr = if (preset == PeriodPreset.CUSTOM) {
                    ReportsFormLogic.periodError(fromRaw, toRaw)
                } else {
                    null
                }
                val promptErr = if (typeId == ReportTypeId.CUSTOM_RANGE) {
                    ReportsFormLogic.customPromptError(prompt)
                } else {
                    null
                }
                val err = periodErr ?: promptErr
                if (err != null) {
                    localError = err
                } else {
                    onCreate(
                        ReportSpec(
                            type = typeId,
                            range = ReportRange(fromRaw.trim(), toRaw.trim()),
                            customPrompt = if (typeId == ReportTypeId.CUSTOM_RANGE) {
                                ReportsFormLogic.capCustomPrompt(prompt)
                            } else {
                                null
                            },
                        ),
                    )
                }
            },
            enabled = !busy,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.btnLargeHit),
        ) {
            Text(if (busy) "Отчёт уже создаётся…" else "Создать отчёт")
        }
        TextButton(
            onClick = onBack,
            enabled = !busy,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.hitMin),
        ) {
            Text("Назад", style = MfText.labelLarge)
        }
        Spacer(Modifier.height(MfSpace.s6))
    }
}

/** Чип-переключатель пресета периода (визуал chipVisual в хите chipHit 48). */
@Composable
private fun PresetChip(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalMfPalette.current
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .heightIn(min = MfSize.chipHit)
            .background(
                Color(if (selected) palette.secondaryContainer else palette.surfaceContainer),
                MfRadius.pill,
            ),
    ) {
        Text(
            label,
            style = MfText.labelLarge,
            color = Color(if (selected) palette.onSecondaryContainer else palette.onSurfaceVariant),
        )
    }
}
