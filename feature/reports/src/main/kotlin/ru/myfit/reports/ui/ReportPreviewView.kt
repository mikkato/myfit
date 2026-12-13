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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.myfit.reports.StoredReport
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfType
import androidx.compose.foundation.isSystemInDarkTheme

/**
 * Предпросмотр сохранённого отчёта (§5.1 ReportPreviewScreen): markdown
 * рендерится примитивным маппингом AST ядра в чанки ([ReportsFormLogic.toChunks]:
 * H1–H3/абзацы/списки — токены MfText по уровню), нижняя строка «Поделиться ·
 * PDF · DOCX · MD» — четыре текстовые кнопки с хит-зоной hitMin, файловые
 * операции и интенты делает вызывающий (:app) через колбэки. Русская ошибка
 * шаринга/сохранения — inline-плашка над кнопками (§4.2/§4.3).
 */
@Composable
fun ReportPreviewView(
    report: StoredReport,
    /** Русская строка ошибки последней операции экспорта (null — чисто). */
    exportError: String? = null,
    /** Родитель занят файловой операцией — кнопки заблокированы. */
    busy: Boolean,
    /** «Поделиться» — ACTION_SEND с content-URI делает :app (ReportShare). */
    onShare: (StoredReport, ReportExportFormat) -> Unit,
    /** «Сохранить в файлы» (MediaStore Downloads) — делает :app. */
    onSave: (StoredReport, ReportExportFormat) -> Unit,
    /** Удаление из истории — вызывается только после текстового подтверждения. */
    onDelete: (Long) -> Unit,
    /** Отбой — возврат в каталог/историю. */
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    val blocks = remember(report.md) { MdPreviewAdapter.parseBlocks(report.md) }
    var confirmingDelete by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        if (report.dry) {
            Text(
                "Отчёт построен без ИИ-анализа",
                style = MfText.bodyMedium,
                color = Color(palette.bannerWarnText),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(palette.bannerWarnBg), MfRadius.shapeSm)
                    .padding(MfSpace.s3),
            )
        }
        blocks.forEach { block ->
            when (block) {
                is MdPreviewAdapter.PreviewBlock.Heading -> Text(
                    block.spans.toAnnotated(),
                    style = when (block.level) {
                        1 -> MfType.titleLarge
                        2 -> MfType.titleMedium
                        else -> MfType.titleSmall
                    },
                    modifier = Modifier.padding(top = MfSpace.s2),
                )
                is MdPreviewAdapter.PreviewBlock.Paragraph -> Text(
                    block.spans.toAnnotated(),
                    style = MfType.bodyMedium,
                )
                is MdPreviewAdapter.PreviewBlock.Bullet -> Text(
                    buildAnnotatedString {
                        append("— ")
                        append(block.spans.toAnnotated())
                    },
                    style = MfType.bodyMedium,
                    color = Color(palette.onSurfaceVariant),
                )
                is MdPreviewAdapter.PreviewBlock.Quote -> Text(
                    block.spans.toAnnotated(),
                    style = MfType.bodyMedium.copy(fontStyle = FontStyle.Italic),
                    color = Color(palette.onSurfaceVariant),
                    modifier = Modifier.padding(start = MfSpace.s3),
                )
                is MdPreviewAdapter.PreviewBlock.Table -> ReportTable(block, Modifier.fillMaxWidth())
            }
        }

        if (exportError != null) {
            Text(
                exportError,
                style = MfText.bodyMedium,
                color = Color(palette.bannerErrText),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(palette.bannerErrBg), MfRadius.shapeSm)
                    .padding(MfSpace.s3),
            )
        }

        // Нижняя строка (§5.1): Поделиться · PDF · DOCX · MD — экспорт = MD-файл
        // «как есть», PDF/DOCX рендерит :app; кнопки текстовые, хит hitMin.
        Row(Modifier.fillMaxWidth()) {
            ExportButton("Поделиться", enabled = !busy, modifier = Modifier.weight(1f)) {
                onShare(report, ReportExportFormat.MD)
            }
            ExportButton("PDF", enabled = !busy, modifier = Modifier.weight(1f)) {
                onShare(report, ReportExportFormat.PDF)
            }
            ExportButton("DOCX", enabled = !busy, modifier = Modifier.weight(1f)) {
                onShare(report, ReportExportFormat.DOCX)
            }
            ExportButton("MD", enabled = !busy, modifier = Modifier.weight(1f)) {
                onSave(report, ReportExportFormat.MD)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            ExportButton("Сохранить PDF", enabled = !busy, modifier = Modifier.weight(1f)) {
                onSave(report, ReportExportFormat.PDF)
            }
            ExportButton("Сохранить DOCX", enabled = !busy, modifier = Modifier.weight(1f)) {
                onSave(report, ReportExportFormat.DOCX)
            }
        }

        // Удаление — текстовая кнопка с подтверждением (доктрина: без корзины).
        if (!confirmingDelete) {
            TextButton(
                onClick = { confirmingDelete = true },
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MfSize.hitMin),
            ) {
                Text("Удалить отчёт", style = MfText.labelLarge)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
            ) {
                Text(
                    "Удалить этот отчёт безвозвратно?",
                    style = MfText.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { onDelete(report.id) },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) {
                    Text("Да, удалить", style = MfText.labelLarge)
                }
                TextButton(
                    onClick = { confirmingDelete = false },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) {
                    Text("Отмена", style = MfText.labelLarge)
                }
            }
        }

        TextButton(
            onClick = onBack,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.hitMin),
        ) {
            Text("Назад", style = MfText.labelLarge)
        }
        Spacer(Modifier.height(MfSpace.s6))
    }
}

/** Текстовая кнопка строки экспорта (хит-паттерн: min hitMin по высоте; вес — из RowScope вызывающего). */
@Composable
private fun ExportButton(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = MfSize.hitMin),
    ) {
        Text(label, style = MfText.labelLarge)
    }
}

/** Inline-спан → AnnotatedString: жирный/курсив/моноширинный (md-выдача ИИ). */
private fun List<MdPreviewAdapter.StyledText>.toAnnotated(): AnnotatedString =
    buildAnnotatedString {
        this@toAnnotated.forEach { span ->
            withStyle(
                SpanStyle(
                    fontWeight = if (span.bold) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (span.italic) FontStyle.Italic else FontStyle.Normal,
                    fontFamily = if (span.code) FontFamily.Monospace else FontFamily.SansSerif,
                ),
            ) { append(span.text) }
        }
    }

/**
 * GFM-таблица отчёта: сетка колонок равного веса, первая строка — шапка
 * (semi-bold + фон), границы — hairline-рамка. Перенос слов — обычный Text.
 */
@Composable
private fun ReportTable(
    block: MdPreviewAdapter.PreviewBlock.Table,
    modifier: Modifier = Modifier,
) {
    val dark = isSystemInDarkTheme()
    val headerBg = if (dark) 0x22FFFFFF else 0x0D000000
    val borderColor = if (dark) 0x33FFFFFF else 0x1F000000
    Column(
        modifier = modifier
            .background(
                Color(if (dark) 0x0AFFFFFF else 0x06000000),
                RoundedCornerShape(10.dp),
            )
            .padding(1.dp),
    ) {
        block.cells.forEachIndexed { rowIndex, row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (rowIndex == 0) Color(headerBg) else Color.Transparent,
                        RoundedCornerShape(if (rowIndex == 0) 9.dp else 0.dp),
                    ),
            ) {
                row.forEach { cell ->
                    Text(
                        cell.toAnnotated(),
                        style = if (rowIndex == 0) MfType.labelMedium else MfType.bodySmall,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(MfSpace.s1))
    // hairline-рамка таблицы без Canvas: нижняя линия под таблицей
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Color(borderColor)),
    )
}
