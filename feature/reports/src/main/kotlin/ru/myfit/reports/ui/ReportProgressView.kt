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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.reports.SectionProgress
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/**
 * Стример генерации (§5.1 ReportProgressScreen): построчный статус секций из
 * потока [SectionProgress] (маппинг в строки — [ReportsFormLogic.sectionRows]),
 * dry-секции получают плашку «Без ИИ-анализа» (bannerWarnBg, §2/§7.1), кнопка
 * «Отменить» просит родителя отменить корутину генерации. Генерацию ведёт
 * родитель — здесь только отображение и отмена.
 */
@Composable
fun ReportProgressView(
    /** Сырой поток событий секций от генератора (порядок = порядок сборки). */
    events: List<SectionProgress>,
    /** Генерация ещё идёт (кнопка «Отменить» активна). */
    generating: Boolean,
    /** Русская плашка бюджета/деградации от родителя (§7.2), null — чисто. */
    budgetWarning: String? = null,
    /** Отмена генерации (cancel scope делает родитель). */
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    val rows = ReportsFormLogic.sectionRows(events)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Text(
            if (generating) "Создание отчёта…" else "Отчёт собран",
            style = MfText.titleLarge,
            modifier = Modifier.padding(vertical = MfSpace.s2),
        )
        if (budgetWarning != null) {
            Text(
                budgetWarning,
                style = MfText.bodyMedium,
                color = Color(palette.bannerWarnText),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(palette.bannerWarnBg), MfRadius.shapeSm)
                    .padding(MfSpace.s3),
            )
        }
        if (rows.isEmpty()) {
            Text(
                "Собираем данные периода…",
                style = MfText.bodyMedium,
                color = Color(palette.onSurfaceVariant),
            )
        }
        rows.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MfSize.hitMin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(row.title, style = MfText.bodyLarge)
                    Text(
                        row.statusLine,
                        style = MfText.bodySmall,
                        color = Color(
                            when {
                                row.running -> palette.onSurfaceVariant
                                row.failed -> palette.bannerWarnText
                                else -> palette.primary
                            },
                        ),
                    )
                }
                // Статус — только текстом: галочек/крестиков в паке глифов нет,
                // Material-иконки вне «Закрыть» запрещены доктриной.
                if (row.failed) {
                    Text(
                        ReportsFormLogic.NO_AI_LABEL,
                        style = MfText.labelInline,
                        color = Color(palette.bannerWarnText),
                        modifier = Modifier
                            .background(Color(palette.bannerWarnBg), MfRadius.shapeXs)
                            .padding(horizontal = MfSpace.s2, vertical = MfSpace.s1),
                    )
                }
            }
        }
        if (generating) {
            TextButton(
                onClick = onCancel,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MfSize.hitMin),
            ) {
                Text("Отменить", style = MfText.labelLarge)
            }
        }
        Spacer(Modifier.height(MfSpace.s6))
    }
}
