package ru.myfit.settings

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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.myfit.charts.ChartSpec
import ru.myfit.charts.compose.MfChart
import ru.myfit.charts.compose.MfRangeChips
import ru.myfit.charts.compose.rememberMfChartState
import ru.myfit.data.SleepDay
import ru.myfit.data.TrendRepository
import ru.myfit.data.VitalsDay
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfIcon
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.glassCard

/**
 * Экран «Динамика» (CHARTS-DESIGN §5.2–§5.3, §5.5): оверлейный контент —
 * рамку MfOverlayScreen рисует родитель (паттерн `weightOpen`). Сегмент-контрол
 * вкладок Шаги | Питание | Сон | Здоровье, чипы диапазона MfRangeChips
 * (общий на вкладки), hero MfChart 168dp + mini 96dp (только Питание/Сон),
 * легенда текстом, итоговая строка, подпись дыр «N дней без данных», тап-
 * подсветка дня (состояние — MfChartState внутри MfChart).
 *
 * Экран ЧИСТЫЙ: ряды поставляет вызывающий (:app/MainScreen, паттерн
 * загрузки веса MainScreen.kt:221-238) — здесь нет ни Context, ни
 * репозиториев. Все строки русские; пустое/мало/ошибка/загрузка — §5.3;
 * хиты >= 48dp; Material-иконок нет.
 *
 * Нумерация вкладок заморожена §5.1 (`trendsTab` в Overlays):
 * 0 = Шаги, 1 = Питание, 2 = Сон, 3 = Здоровье.
 */
@Composable
fun TrendsScreen(
    /** Границы окна 'YYYY-MM-DD' (включительно) — считает вызывающий. */
    fromDay: String,
    toDay: String,
    /** Ряд вкладки «Шаги» — TrendRepository.stepsRange. */
    stepsRows: List<TrendRepository.StepsDay>,
    /** Ряд вкладки «Питание» — TrendRepository.nutritionRange. */
    nutritionRows: List<TrendRepository.NutritionDay>,
    /** Ступенчатая норма — TrendRepository.normTargetsRange (разрежен). */
    normTargets: Map<String, Double>,
    /** Ряд вкладки «Сон» — SleepRepository.range. */
    sleepRows: List<SleepDay>,
    /** Ряд вкладки «Здоровье» — VitalsRepository.range. */
    vitalsRows: List<VitalsDay>,
    /** Активный диапазон (7|30|90|365) — хранит вызывающий (SettingsKv). */
    rangeDays: Int,
    onRange: (Int) -> Unit,
    /** 0..3 — та же нумерация, что trendsTab. */
    selectedTab: Int,
    onTab: (Int) -> Unit,
    /** Тап по дню hero-графика (§5.5 v1: подсветка внутри MfChart, сигнал наружу). */
    onDayTap: (String) -> Unit,
    /** Ряд загрузки ещё не готов (LaunchedEffect вызывающего). */
    loading: Boolean = false,
    /** runCatching читателя провалился — плашка ошибки §5.3 (null — ок). */
    errorMessage: String? = null,
    /** Плитка «Вес →» на вкладке Здоровье открывает существующий weightOpen. */
    onOpenWeight: () -> Unit = {},
    /** Числовые плитки Здоровье (%жира / VO2max + дельта за 90 дней, null — нет данных). */
    bodyFatPct: Double? = null,
    bodyFatPctDelta90: Double? = null,
    vo2Max: Double? = null,
    vo2MaxDelta90: Double? = null,
    /** Предупреждение вызывающего (напр. нехватка памяти устройства); null — нет. */
    warningMessage: String? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        TrendTabs(selected = selectedTab, onSelect = onTab)
        MfRangeChips(selectedDays = rangeDays, onSelect = onRange)

        if (warningMessage != null) {
            BannerBar(warningMessage, palette.bannerWarnBg, palette.bannerWarnText)
        }
        if (errorMessage != null) {
            BannerBar(
                "Не удалось прочитать данные. Закройте экран и откройте снова.",
                palette.bannerErrBg,
                palette.bannerErrText,
            )
            Spacer(Modifier.height(MfSpace.s6))
            return@Column
        }
        if (loading) {
            Text(
                "Загружаем данные…",
                style = MfText.bodyMedium,
                color = Color(palette.onSurfaceVariant),
                modifier = Modifier.padding(vertical = MfSpace.s4),
            )
            return@Column
        }

        val tab = selectedTab.coerceIn(0, TrendSpecs.TAB_TITLES.lastIndex)
        val heroSpec: ChartSpec
        val summary: String?
        val sourceHint: String
        val miniSpec: ChartSpec?
        // Сырые фактические значения вкладки — для подписи дыр (первая
        // серия hero на Шагах разрезана «в цели/недобор» — не годится).
        val gapText: String?
        when (tab) {
            TrendSpecs.TAB_STEPS -> {
                heroSpec = TrendSpecs.stepsSpec(fromDay, toDay, stepsRows)
                summary = TrendSpecs.stepsSummary(stepsRows)
                sourceHint = "шаги появятся после синхронизации часов или телефона"
                miniSpec = null
                gapText = TrendSpecs.gapDaysText(
                    fromDay, toDay, stepsRows.associate { it.day to it.steps.toDouble() },
                )
            }
            TrendSpecs.TAB_NUTRITION -> {
                heroSpec = TrendSpecs.nutritionSpec(fromDay, toDay, nutritionRows, normTargets)
                summary = TrendSpecs.nutritionSummary(nutritionRows)
                sourceHint = "заполните Дневник питания"
                miniSpec = TrendSpecs.macrosSpec(fromDay, toDay, nutritionRows)
                gapText = TrendSpecs.gapDaysText(
                    fromDay, toDay, nutritionRows.associate { it.day to it.kcal },
                )
            }
            TrendSpecs.TAB_SLEEP -> {
                heroSpec = TrendSpecs.sleepSpec(fromDay, toDay, sleepRows)
                summary = TrendSpecs.sleepSummary(sleepRows)
                sourceHint = "сон появится после синхронизации часов"
                miniSpec = TrendSpecs.sleepShareSpec(fromDay, toDay, sleepRows)
                gapText = TrendSpecs.gapDaysText(
                    fromDay, toDay, sleepRows.associate { it.day to it.durationMin.toDouble() },
                )
            }
            else -> {
                heroSpec = TrendSpecs.vitalsSpec(fromDay, toDay, vitalsRows)
                summary = TrendSpecs.vitalsSummary(fromDay, toDay, vitalsRows)
                sourceHint = "пульс и HRV появятся после синхронизации часов"
                miniSpec = null
                gapText = TrendSpecs.gapDaysText(
                    fromDay, toDay,
                    vitalsRows.mapNotNull { v -> v.restingHr?.let { v.day to it.toDouble() } }.toMap(),
                )
            }
        }

        // Всё пусто (ни hero, ни mini, ни итога) — экран-заглушка (§5.3).
        val miniEnough = miniSpec != null && TrendSpecs.hasEnoughData(miniSpec)
        if (!TrendSpecs.hasEnoughData(heroSpec) && summary == null && !miniEnough) {
            EmptyHero(palette.onSurfaceVariant)
        } else {
            // Hero: 168dp (MfSize.ringD), стеклянная карточка md12.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassCard(),
            ) {
                if (TrendSpecs.hasEnoughData(heroSpec)) {
                    MfChart(
                        spec = heroSpec,
                        modifier = Modifier.fillMaxWidth(),
                        state = rememberMfChartState(),
                        onDayTap = onDayTap,
                        height = MfSize.ringD,
                    )
                    // Легенда — текстом (доступность §8.7, доктрина C-5).
                    Text(
                        heroSpec.legend.joinToString(" · ") { it.label },
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                    // Итог окна («в среднем 7 940 · цель достигнута 4 из 7»).
                    summary?.let {
                        Text(it, style = MfText.titleMedium)
                    }
                    // Дыры > 20 % окна — подпись под осью (§3.4).
                    gapText?.let {
                        Text(
                            it,
                            style = MfText.bodySmall,
                            color = Color(palette.onSurfaceVariant),
                        )
                    }
                } else {
                    Text(
                        "Данных пока мало — график появится после 3 дней записей",
                        style = MfText.bodyMedium,
                        modifier = Modifier.padding(top = MfSpace.s2),
                    )
                    Text(
                        sourceHint,
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
                Spacer(Modifier.height(MfSpace.s2))
            }

            // Mini 96dp — только Питание (БЖУ) и Сон (доля глубокого+REM).
            if (miniSpec != null && miniEnough) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassCard(),
                ) {
                    MfChart(
                        spec = miniSpec,
                        modifier = Modifier.fillMaxWidth(),
                        state = rememberMfChartState(),
                        onDayTap = null, // мини неинтерактивны (hero — единственный тап-слой)
                        height = 96.dp,
                    )
                    Text(
                        miniSpec.legend.joinToString(" · ") { it.label },
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                    Spacer(Modifier.height(MfSpace.s2))
                }
            }

            // Вкладка «Здоровье»: ниже — плитка «Вес →» + числа %жира/VO2max (§5.2).
            if (tab == TrendSpecs.TAB_HEALTH) {
                HealthExtras(
                    onOpenWeight = onOpenWeight,
                    bodyFatPct = bodyFatPct,
                    bodyFatPctDelta90 = bodyFatPctDelta90,
                    vo2Max = vo2Max,
                    vo2MaxDelta90 = vo2MaxDelta90,
                )
            }
        }
        Spacer(Modifier.height(MfSpace.s6))
    }
}

/** Сегмент-контрол вкладок: визуал чипа 32 в хите 48, pill, selected —
 *  secondaryContainer (тот же визуал, что RangeChip веса / MfRangeChips). */
@Composable
private fun TrendTabs(selected: Int, onSelect: (Int) -> Unit) {
    val palette = LocalMfPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
        TrendSpecs.TAB_TITLES.forEachIndexed { index, title ->
            TextButton(
                onClick = { onSelect(index) },
                modifier = Modifier
                    .heightIn(min = MfSize.chipHit)
                    .background(
                        Color(if (index == selected) palette.secondaryContainer else palette.surfaceContainer),
                        MfRadius.pill,
                    ),
            ) {
                Text(
                    title,
                    style = MfText.labelLarge,
                    color = Color(
                        if (index == selected) palette.onSecondaryContainer else palette.onSurfaceVariant,
                    ),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Русская плашка-баннер (warn/err) — фон роли + текст роли, радиус sm. */
@Composable
private fun BannerBar(message: String, bg: Int, fg: Int) {
    Text(
        message,
        style = MfText.bodyMedium,
        color = Color(fg),
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(bg), MfRadius.shapeSm)
            .padding(MfSpace.s3),
    )
}

/** Пустой экран целиком: глиф linechart heroEmpty + русская строка (§5.3). */
@Composable
private fun EmptyHero(onSurfaceVariant: Int) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = MfSpace.s8),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        MfGlyph(
            glyph = MfGlyph.linechart,
            desc = "",
            size = MfIcon.heroEmpty,
            tint = Color(onSurfaceVariant),
        )
        Text(
            "Динамика начнётся, как только появятся данные",
            style = MfText.bodyMedium,
            color = Color(onSurfaceVariant),
        )
    }
}

/** Плитка «Вес →» (открывает weightOpen) + числа %жира/VO2max с дельтой (§5.2). */
@Composable
private fun HealthExtras(
    onOpenWeight: () -> Unit,
    bodyFatPct: Double?,
    bodyFatPctDelta90: Double?,
    vo2Max: Double?,
    vo2MaxDelta90: Double?,
) {
    val palette = LocalMfPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .glassCard()
            .heightIn(min = MfSize.rowListMin)
            .clickable(onClick = onOpenWeight)
            .padding(horizontal = MfSpace.s4, vertical = MfSpace.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        MfGlyph(glyph = MfGlyph.scale, desc = "", tint = Color(palette.primary))
        Text("Вес", style = MfText.bodyLarge, modifier = Modifier.weight(1f))
        // Стрелка — текстом: Material-иконок нет (доктрина).
        Text("→", style = MfText.bodyLarge, color = Color(palette.onSurfaceVariant))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
        MetricTile("Жир, %", bodyFatPct, bodyFatPctDelta90, Modifier.weight(1f))
        MetricTile("VO₂max", vo2Max, vo2MaxDelta90, Modifier.weight(1f))
    }
}

/** Числовая плитка: метрика + значение + дельта за 90 дней («+1,2 за 90 дней»). */
@Composable
private fun MetricTile(label: String, value: Double?, delta90: Double?, modifier: Modifier = Modifier) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .glassCard()
            .heightIn(min = MfSize.rowListMin)
            .padding(horizontal = MfSpace.s3, vertical = MfSpace.s2),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
    ) {
        Text(label, style = MfText.bodySmall, color = Color(palette.onSurfaceVariant))
        Text(
            value?.let { TrendSpecs.fmt1(it) } ?: "—",
            style = MfText.numberTable,
        )
        delta90?.let {
            val sign = if (it > 0) "+" else ""
            Text(
                "$sign${TrendSpecs.fmt1(it)} за 90 дней",
                style = MfText.labelInline,
                color = Color(palette.onSurfaceVariant),
            )
        }
    }
}
