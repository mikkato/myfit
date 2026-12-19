package ru.myfit.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ru.myfit.data.SleepDay
import ru.myfit.data.TrendRepository
import ru.myfit.data.VitalsDay
import ru.myfit.data.WeightEntry
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfWarnPlate
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/**
 * Страница «Данные» (правка владельца 19.12): все загруженные данные здоровья
 * — шаги, сон, вес, витальные (таблицы общие с импортом ZIP и облаком Huawei
 * Health) — списками по вкладкам + кнопка «Анализ ИИ» (движок собирает :app,
 * оверлей результата — RationAnalysisOverlay-паттерн).
 *
 * Экран безCONTEXT-чистый (TrendsScreen-доктрина): строки приходят извне,
 * здесь только отрисовка; пустые разделы честно показывают «нет данных».
 */

/** Снимок состояния ИИ-анализа страницы (кэш ответа живёт у вызывающего). */
data class HuaweiDataAiState(
    val answer: String? = null,
    val running: Boolean = false,
    val aiUnavailable: Boolean = false,
    val error: String? = null,
    val hasData: Boolean = false,
)

private val TABS = listOf("Шаги", "Сон", "Вес", "Витальные")

@Composable
fun HuaweiDataScreen(
    stepsRows: List<TrendRepository.StepsDay>,
    sleepRows: List<SleepDay>,
    weightRows: List<WeightEntry>,
    vitalsRows: List<VitalsDay>,
    loading: Boolean,
    errorMessage: String?,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    aiState: HuaweiDataAiState,
    onRunAi: () -> Unit,
    /**
     * Слот ответа ИИ под кнопкой (рендерит вызывающий — ChatMarkdownLite живёт
     * в :feature:ai-chat, сюда зависимость не тянем).
     */
    answerSlot: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = MfSpace.s3),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        if (loading) {
            Text("Загружаем данные…", style = MfText.bodyMedium,
                color = Color(palette.onSurfaceVariant))
            return@Column
        }
        errorMessage?.let { MfWarnPlate(it) }

        // Вкладки разделов — как чипы вкладок TrendsScreen.
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
            TABS.forEachIndexed { index, title ->
                val active = index == selectedTab
                Text(
                    title,
                    style = MfText.labelLarge,
                    color = Color(if (active) palette.onSecondaryContainer else palette.onSurfaceVariant),
                    modifier = Modifier
                        .clickable { onSelectTab(index) }
                        .background(
                            Color(if (active) palette.secondaryContainer
                                  else palette.surfaceContainer),
                            MfRadius.shapeSm,
                        )
                        .heightIn(min = MfSize.chipHit)
                        .padding(horizontal = MfSpace.s3, vertical = MfSpace.s2),
                )
            }
        }

        when (selectedTab) {
            0 -> rowsList(
                stepsRows.sortedByDescending { it.day }.map { row ->
                    "${row.day} · ${row.steps} шагов" +
                        (row.distanceM?.let { " · ${(it / 1000.0 * 10).toInt() / 10.0} км" } ?: "") +
                        " · ${sourceRu(row.source)}"
                },
                "Шагов ещё нет — синхронизируйте часы или импортируйте архив.",
            )
            1 -> rowsList(
                sleepRows.sortedByDescending { it.day }.map { row ->
                    "${row.day} · ${row.durationMin / 60} ч ${row.durationMin % 60} мин" +
                        (row.deepMin?.let { " · глуб. ${it / 60} ч ${it % 60} м" } ?: "") +
                        (row.remMin?.let { " · REM ${it} м" } ?: "") +
                        (row.bedTime?.let { " · $it–${row.wakeTime ?: "?"}" } ?: "") +
                        " · ${sourceRu(row.source)}"
                },
                "Данных о сне ещё нет.",
            )
            2 -> rowsList(
                weightRows.sortedByDescending { it.day }.map { row ->
                    "${row.day} · ${fmtKg(row.weightKg)} · ${sourceRu(row.source)}"
                },
                "Записей веса ещё нет.",
            )
            else -> rowsList(
                vitalsRows.sortedByDescending { it.day }.map { row ->
                    buildString {
                        append(row.day)
                        row.restingHr?.let { append(" · пульс $it") }
                        row.hrvMs?.let { append(" · HRV ${it.toInt()} мс") }
                        row.spo2Avg?.let { append(" · SpO2 ${it.toInt()}%") }
                        row.bodyFatPct?.let { append(" · жир ${it.toInt()}%") }
                        row.vo2Max?.let { append(" · VO2 ${it.toInt()}") }
                        append(" · ${sourceRu(row.source)}")
                    }
                },
                "Витальных метрик ещё нет.",
            )
        }

        // Анализ ИИ — по кнопке (patern RationAnalysisOverlay; сам ответ
        // показывает оверлей вызывающего).
        Button(
            onClick = onRunAi,
            enabled = aiState.hasData && !aiState.running,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.btnLargeHit),
        ) {
            Text(if (aiState.running) "Анализируем…" else "Анализ ИИ")
        }
        if (aiState.aiUnavailable) {
            MfWarnPlate("ИИ недоступен — настройте LLM-эндпоинт в Настройках.")
        }
        aiState.error?.let { MfWarnPlate(it) }
        answerSlot?.invoke()
        Spacer(Modifier.height(MfSpace.s6))
    }
}

@Composable
private fun rowsList(lines: List<String>, emptyText: String) {
    val palette = LocalMfPalette.current
    if (lines.isEmpty()) {
        Text(emptyText, style = MfText.bodyMedium,
            color = Color(palette.onSurfaceVariant))
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(palette.surfaceContainer), MfRadius.shapeMd)
            .padding(horizontal = MfSpace.s3, vertical = MfSpace.s2),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        lines.forEach { line ->
            Text(line, style = MfText.bodySmall, color = Color(palette.onSurface))
        }
    }
}

private fun sourceRu(source: String): String = when (source) {
    "zip" -> "архив Huawei"
    "hc" -> "Health Connect"
    "manual" -> "вручную"
    "sensor" -> "телефон"
    else -> source
}
