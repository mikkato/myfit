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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.reports.ReportRange
import ru.myfit.reports.ReportSpec
import ru.myfit.reports.ReportSummary
import ru.myfit.reports.ReportTypeId
import ru.myfit.reports.SectionProgress
import ru.myfit.reports.StoredReport
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfIcon
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.glassCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Stage экрана «Отчёты» — держит родитель (ViewModel/состояние оверлея):
 * каталог → форма периода → прогресс генерации → предпросмотр.
 */
sealed interface ReportsStage {
    /** Каталог 7 типов + история. */
    data object Catalog : ReportsStage

    /** Форма периода для [type] (§5.1 ReportPeriodSheet). */
    data class Period(val type: ReportTypeId) : ReportsStage

    /** Стример секций (§5.1): события генератора + флаг «ещё идёт». */
    data class Progress(
        val events: List<SectionProgress>,
        val generating: Boolean,
    ) : ReportsStage

    /** Предпросмотр открытого/свежесобранного отчёта (§5.1). */
    data class Preview(val report: StoredReport) : ReportsStage
}

/**
 * Корень оверлея «Отчёты» (§5.1/§5.3; рисуется как контент Column внутри
 * родительского MfOverlayScreen — крест «Закрыть» даёт оверлей). Экран
 * безContext-чистый: генерация, файлы и интенты — колбэки, движок и БД живут
 * за родителем. Каталог — 7 карточек из [ReportTypeId] (заголовки/подзаголовки
 * каталога, глифы ui3_*); «Отчёт к цели» задизейблен без целевого веса (§1.6).
 */
@Composable
fun ReportsScreen(
    stage: ReportsStage,
    /** Сохранённая история (ReportsRepository.history без md). */
    summaries: List<ReportSummary>,
    /** Тап «Создать» на карточке → форма периода. */
    onSelectType: (ReportTypeId) -> Unit,
    /** Период выбран и валиден → родитель запускает ReportGenerator.generate. */
    onGenerate: (ReportSpec) -> Unit,
    /** Отмена генерации (cancel scope делает родитель). */
    onCancelGeneration: () -> Unit,
    /** Тап по строке истории → родитель грузит StoredReport (get) и открывает Preview. */
    onOpenReport: (id: Long) -> Unit,
    /** «Сохранить в файлы» (MediaStore Downloads делает :app). */
    onSave: (report: StoredReport, format: ReportExportFormat) -> Unit,
    /** «Поделиться» (FileProvider URI + ACTION_SEND делает :app, MIME по формату). */
    onShare: (report: StoredReport, format: ReportExportFormat) -> Unit,
    /** Удаление из истории/предпросмотра (после текстового подтверждения). */
    onDelete: (id: Long) -> Unit,
    /** Возврат из формы периода / предпросмотра в каталог. */
    onBackToCatalog: () -> Unit,
    modifier: Modifier = Modifier,
    /** Сегодняшний ключ суток (сутки 04:00) — пресеты периода; по умолчанию — реальный today. */
    todayKey: String = ReportRange.todayKey(),
    /** Целевой вес в профиле задан (§1.6 предусловие; false → карточка «к цели» заблокирована). */
    goalWeightSet: Boolean = true,
    /** Русская плашка бюджета (§7.2: budgetGate отклонил → сухой отчёт/предупреждение), null — чисто. */
    budgetWarning: String? = null,
    /** Эндпоинт ИИ не настроен — плашка «сухого» режима (§5.1), генерация dry разрешена. */
    aiUnavailable: Boolean = false,
    /** Русская строка формы периода (ошибка данных периода §7.3 от родителя). */
    formError: String? = null,
    /** Русская ошибка последней файловой операции предпросмотра. */
    exportError: String? = null,
    /** Родитель занят (генерация/rewrite/файл) — элементы блокируются. */
    busy: Boolean = false,
) {
    when (stage) {
        is ReportsStage.Catalog -> CatalogPage(
            summaries = summaries,
            goalWeightSet = goalWeightSet,
            budgetWarning = budgetWarning,
            aiUnavailable = aiUnavailable,
            busy = busy,
            onSelectType = onSelectType,
            onOpenReport = onOpenReport,
            onDelete = onDelete,
            modifier = modifier,
        )
        is ReportsStage.Period -> ReportPeriodSheet(
            typeId = stage.type,
            todayKey = todayKey,
            formError = formError,
            busy = busy,
            onCreate = onGenerate,
            onBack = onBackToCatalog,
            modifier = modifier,
        )
        is ReportsStage.Progress -> ReportProgressView(
            events = stage.events,
            generating = stage.generating,
            budgetWarning = budgetWarning,
            onCancel = onCancelGeneration,
            modifier = modifier,
        )
        is ReportsStage.Preview -> ReportPreviewView(
            report = stage.report,
            exportError = exportError,
            busy = busy,
            onShare = onShare,
            onSave = onSave,
            onDelete = onDelete,
            onBack = onBackToCatalog,
            modifier = modifier,
        )
    }
}

/** Каталог: 7 карточек типов (§1) + секция «История отчётов» + пустое состояние. */
@Composable
private fun CatalogPage(
    summaries: List<ReportSummary>,
    goalWeightSet: Boolean,
    budgetWarning: String?,
    aiUnavailable: Boolean,
    busy: Boolean,
    onSelectType: (ReportTypeId) -> Unit,
    onOpenReport: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        if (aiUnavailable) {
            WarnBanner("LLM-эндпоинт не настроен — отчёт будет без ИИ-анализа.")
        }
        if (budgetWarning != null) {
            WarnBanner(budgetWarning)
        }

        ReportTypeId.entries.forEach { type ->
            val locked = type == ReportTypeId.GOAL_PROGRESS && !goalWeightSet
            ReportTypeCard(
                type = type,
                enabled = !locked && !busy,
                lockedNote = if (locked) "Сначала укажите целевой вес в профиле" else null,
                onClick = { onSelectType(type) },
            )
        }

        Text(
            "История отчётов",
            style = MfText.titleMedium,
            modifier = Modifier.padding(top = MfSpace.s2),
        )
        if (summaries.isEmpty()) {
            Text(
                "Отчётов пока нет — создайте первый выше.",
                style = MfText.bodyMedium,
                color = Color(palette.onSurfaceVariant),
            )
        }
        summaries.forEach { summary ->
            HistoryRow(summary = summary, onOpen = { onOpenReport(summary.id) }, onDelete = onDelete)
        }
        Spacer(Modifier.height(MfSpace.s6))
    }
}

/** Русская предупреждающая плашка (bannerWarnBg, §1.1/§7). */
@Composable
private fun WarnBanner(text: String) {
    val palette = LocalMfPalette.current
    Text(
        text,
        style = MfText.bodyMedium,
        color = Color(palette.bannerWarnText),
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(palette.bannerWarnBg), MfRadius.shapeSm)
            .padding(MfSpace.s3),
    )
}

/**
 * Карточка типа отчёта (§5.1): стеклянная подложка, глиф-плашка из пака ui3_*,
 * заголовок/подзаголовок каталога, кнопка «Создать» (хит hitMin). При
 * предусловии §1.6 — русская строка блокировки вместо кнопки.
 */
@Composable
private fun ReportTypeCard(
    type: ReportTypeId,
    enabled: Boolean,
    lockedNote: String?,
    onClick: () -> Unit,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glassCard()
            .padding(MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
        ) {
            MfGlyph(
                glyph = glyphFor(type.glyph),
                desc = type.title,
                size = MfIcon.bar,
                tint = Color(palette.primary),
            )
            Column(Modifier.weight(1f)) {
                Text(type.title, style = MfText.titleMedium)
                Text(
                    type.subtitle,
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
        }
        if (lockedNote != null) {
            Text(
                lockedNote,
                style = MfText.bodySmall,
                color = Color(palette.bannerWarnText),
            )
        } else {
            TextButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MfSize.hitMin),
            ) {
                Text("Создать", style = MfText.labelLarge)
            }
        }
    }
}

/** Строка истории (rowListMin 56): заголовок + период/дата + dry-метка + «Удалить». */
@Composable
private fun HistoryRow(
    summary: ReportSummary,
    onOpen: () -> Unit,
    onDelete: (Long) -> Unit,
) {
    val palette = LocalMfPalette.current
    var confirming by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(palette.surfaceContainer), MfRadius.shapeSm),
    ) {
        TextButton(
            onClick = onOpen,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.rowListMin),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(summary.title, style = MfText.bodyLarge)
                    Text(
                        "${summary.periodStart} — ${summary.periodEnd} · " +
                            fmtDay(summary.createdAt),
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
                if (summary.dry) {
                    Text(
                        "без ИИ",
                        style = MfText.labelInline,
                        color = Color(palette.bannerWarnText),
                        modifier = Modifier
                            .background(Color(palette.bannerWarnBg), MfRadius.shapeXs)
                            .padding(horizontal = MfSpace.s2, vertical = MfSpace.s1),
                    )
                }
            }
        }
        if (!confirming) {
            TextButton(
                onClick = { confirming = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MfSize.hitMin),
            ) {
                Text("Удалить", style = MfText.labelLarge)
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = MfSpace.s1),
                horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
            ) {
                TextButton(
                    onClick = { onDelete(summary.id) },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) {
                    Text("Да, удалить", style = MfText.labelLarge)
                }
                TextButton(
                    onClick = { confirming = false },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) {
                    Text("Отмена", style = MfText.labelLarge)
                }
            }
        }
    }
}

/** Маппинг имён глифов каталога (§5.1: существующие ui3_*, новых растров нет). */
private fun glyphFor(name: String): Int = when (name) {
    "linechart" -> MfGlyph.linechart
    "barchart" -> MfGlyph.barchart
    "scale" -> MfGlyph.scale
    "moon" -> MfGlyph.moon
    "steps" -> MfGlyph.steps
    "target" -> MfGlyph.target
    "sparkles" -> MfGlyph.sparkles
    else -> MfGlyph.barchart
}

/** Дата создания строки истории (dd.MM.yyyy, локальная зона). */
private fun fmtDay(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(epochMs).atZone(zone)
        .format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
