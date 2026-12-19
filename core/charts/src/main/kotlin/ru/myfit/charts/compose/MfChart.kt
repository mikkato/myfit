package ru.myfit.charts.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ru.myfit.charts.ChartGeometry
import ru.myfit.charts.ChartLayout
import ru.myfit.charts.ChartSpec
import ru.myfit.charts.ChartWarn
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfText
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Универсальный график myfit (CHARTS-DESIGN §2): remember(spec) -> план
 * [ChartLayout], Canvas с backend [DrawScopePainter], тап по ближайшему бину
 * (бинарный поиск [ChartGeometry.hitIndex]), подписи осей / цели / легенды —
 * `Text` поверх Box (холст текст не рисует, доктрина WeightScreen).
 *
 * Пустое состояние (< 3 точек с значением, §3.5) рисуется НЕ здесь, а
 * экраном-хозяином по [ChartSpec.emptyText]; здесь только подпись дыр
 * «N дней без данных» (§3.4, доля > 0.2).
 */
@Composable
fun MfChart(
    spec: ChartSpec,
    modifier: Modifier = Modifier,
    state: MfChartState = rememberMfChartState(),
    onDayTap: ((String) -> Unit)? = null,   // null — интерактив выключен
    height: Dp = MfSize.ringD,              // hero 168dp; mini вызывают с 96.dp
) {
    val mfPalette = LocalMfPalette.current
    val palette = ChartPalette.remember()
    // Правка 19.12: план строится из спецификации без выключенных тумблерами
    // легенды серий; inset — чтобы крайние бары не обрезались кромками (D4).
    val visibleSpec = remember(spec, state.hiddenIds) { spec.withoutHidden(state.hiddenIds) }
    val plan = remember(visibleSpec) { ChartLayout.of(visibleSpec) }
    // Ширина бара по «черновой» геометрии без inset, inset — половина бара + 2dp.
    val pxPerDp = with(LocalDensity.current) { 1.dp.toPx() }
    fun insetFor(widthPx: Float, heightPx: Float): Float {
        if (!plan.barMode || plan.days.size < 2) return 0f
        val provisional = ChartGeometry(plan.days.size, widthPx, heightPx)
        return provisional.barWidthPx(plan.barSeries.size.coerceAtLeast(1)) / 2f + 2f * pxPerDp
    }
    val dayIndex = remember(plan) { plan.days.withIndex().associate { (i, d) -> d to i } }
    val highlight = state.selectedDay?.let { dayIndex[it] } ?: -1

    // Доля подписи «цель» вычислена ДО рисования (та же математика, что
    // WeightScreen:155-169 — запись в state из draw-фазы запрещена);
    // fraction — снизу вверх (§2), отступ сверху = height * (1 - frac).
    val goalFrac: Float? = plan.goalValue?.takeIf { !plan.isEmpty }
        ?.let { 1f - plan.scale.fraction(it) }
    // Значение подсвеченного дня берём из фактической серии: бар-серии BAR
    // (правка 19.12 — тап по «недоборному» дню больше не молчит), иначе первая.
    val refPoints = (plan.barSeries.firstOrNull() ?: visibleSpec.series.firstOrNull())?.points
        ?: emptyList()
    val selectedValue: Double? = state.selectedDay?.let { d ->
        refPoints.firstOrNull { it.day == d }?.value
    }

    Column(modifier = modifier.semantics { contentDescription = spec.semanticsLabel }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .then(
                        if (onDayTap != null && plan.days.isNotEmpty()) {
                            Modifier.pointerInput(plan, spec, state.hiddenIds) {
                                detectTapGestures { offset ->
                                    val geom = ChartGeometry(
                                        plan.days.size, size.width.toFloat(), size.height.toFloat(),
                                        insetFor(size.width.toFloat(), size.height.toFloat()),
                                    )
                                    val i = geom.hitIndex(offset.x)
                                    if (i in plan.days.indices) {
                                        val day = plan.days[i]
                                        // Повторный тап в тот же бин снимает выбор (§5.5).
                                        if (state.selectedDay == day) {
                                            state.selectedDay = null
                                        } else {
                                            state.selectedDay = day
                                            onDayTap(day)
                                        }
                                    }
                                }
                            }
                        } else Modifier
                    ),
            ) {
                if (plan.isEmpty) return@Canvas
                val geom = ChartGeometry(
                    plan.days.size, size.width, size.height,
                    insetFor(size.width, size.height),
                )
                ChartLayout.draw(
                    canvas = DrawScopePainter(this),
                    plan = plan,
                    geom = geom,
                    colorOf = { style -> palette.argb(style) },
                    baseLineArgb = palette.gridArgb,
                    holeArgb = palette.holeArgb,
                    highlightIndex = highlight,
                    dp = { d -> d.dp.toPx() },
                )
            }

            // Подписи Y: три Text слева (верх/середина/низ, §3).
            if (!plan.isEmpty) {
                Text(
                    fmtAxisValue(plan.scale.max),
                    style = MfText.labelInline,
                    color = Color(mfPalette.onSurfaceVariant),
                    modifier = Modifier.align(Alignment.TopStart),
                )
                Text(
                    fmtAxisValue((plan.scale.min + plan.scale.max) / 2.0),
                    style = MfText.labelInline,
                    color = Color(mfPalette.onSurfaceVariant),
                    modifier = Modifier.align(Alignment.CenterStart),
                )
                Text(
                    fmtAxisValue(plan.scale.min),
                    style = MfText.labelInline,
                    color = Color(mfPalette.onSurfaceVariant),
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }

            // Подпись цели — ТЕКСТОМ справа (P-4; coerce-границы WeightScreen:228).
            goalFrac?.let { frac ->
                Text(
                    spec.goalLabel,
                    style = MfText.labelInline,
                    color = Color(mfPalette.outline),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = (height * frac).coerceIn(0.dp, height - 16.dp)),
                )
            }

            // Подсветка дня: подпись значения у верхней кромки (§5.5).
            selectedValue?.let { v ->
                Text(
                    fmtAxisValue(v),
                    style = MfText.labelInline,
                    color = Color(mfPalette.primary),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 2.dp),
                )
            }
        }

        // X-оси: первая и последняя дата окна («d MMM», ru — WeightScreen:279).
        if (plan.days.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
            ) {
                Text(fmtShortDay(plan.days.first()), style = MfText.labelInline, color = Color(mfPalette.onSurfaceVariant))
                Text(fmtShortDay(plan.days.last()), style = MfText.labelInline, color = Color(mfPalette.onSurfaceVariant))
            }
        }

        // Подпись дыр > 20 % окна рисует экран-хозяин по сырым строкам:
        // правка 19.12 (D3) — своя подпись от «разрезанной» серии врала
        // («дыра» = каждый недоборный день) и противоречила корректной.
    }
}

/** 'd MMM' ru-локаль (прецедент WeightScreen:279-282, сокр. месяц). */
private val SHORT_DAY_FMT = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru"))

private fun fmtShortDay(day: String): String =
    runCatching { LocalDate.parse(day).format(SHORT_DAY_FMT) }.getOrDefault(day)

/** Ось/подпись: целые без дробей, иначе одна цифра с русской запятой (§3). */
internal fun fmtAxisValue(v: Double): String =
    if (v == kotlin.math.floor(v) && kotlin.math.abs(v) < 1e15) v.toLong().toString()
    else String.format(Locale.forLanguageTag("ru"), "%.1f", v)
