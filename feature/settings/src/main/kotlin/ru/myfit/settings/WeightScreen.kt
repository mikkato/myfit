package ru.myfit.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.myfit.nutrition.BodyAssess
import ru.myfit.nutrition.WeightTrend
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfEmptyState
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfPillChip
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.glassCard
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Оверлей «Вес» (ТЗ §3.2/§9.1, UI-DOC §8.7, A-M4): Canvas-график окна 30/90
 * (чипы-переключатель), линия факта (primary 2dp), EMA-7 (stepsAccent 2dp
 * пунктир §8.7), горизонталь цели goal_weight_kg (outline, подпись «цель»),
 * плато-баннер bannerWarnBg «14 дней без движения (±5 %)», список замеров с
 * удалением (хит 48). Экран чистый: ряд [series] поставляет вызывающий
 * (WeightTrend.series + window), [entries] — полная история newest-first.
 * [tailSection] — слот в конце скролла (M5-4: родитель кладёт туда
 * «Визуальную оценку» / «Список добора белка»; экран про них не знает —
 * чистота контракта сохранена).
 */
@Composable
fun WeightScreen(
    series: WeightTrend.Series,
    entries: List<WeightTrend.Entry>,
    rangeDays: Int,
    onRangeChange: (Int) -> Unit,
    onDelete: (WeightTrend.Entry) -> Unit,
    modifier: Modifier = Modifier,
    tailSection: (@Composable () -> Unit)? = null,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            // Под плавающим FAB (дашборд-норма 13.12).
            .padding(bottom = MfSize.scrollBottomFab),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        // Чипы-переключатель окна (визуал chipVisual 32 в хите chipHit 48).
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
            MfPillChip("30 дней", selected = rangeDays == WeightTrend.RANGE_30) {
                onRangeChange(WeightTrend.RANGE_30)
            }
            MfPillChip("90 дней", selected = rangeDays == WeightTrend.RANGE_90) {
                onRangeChange(WeightTrend.RANGE_90)
            }
        }

        if (series.days.isEmpty()) {
            MfEmptyState(
                glyph = MfGlyph.scale,
                text = "Замеров пока нет — взвесьтесь, чтобы увидеть динамику.",
            )
        } else {
            // Блок графика + легенды — стеклянная карточка (§1.8).
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassCard()
                    .padding(MfSpace.s3),
                verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
            ) {
                WeightChart(series, modifier = Modifier.semantics { contentDescription = "График веса" })
                // Легенда: линии различимы и текстом, не только цветом (§8.7).
                Text(
                    "Сплошная — вес по дням, пунктир — тренд EMA-7" +
                        (series.goalKg?.let { ", горизонталь — цель ${fmtKg(it)}" } ?: ""),
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
            if (series.plateau) {
                Text(
                    "14 дней без движения (±5 %)",
                    style = MfText.bodyMedium,
                    color = Color(palette.bannerWarnText),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(palette.bannerWarnBg), MfRadius.shapeSm)
                        .padding(MfSpace.s3),
                )
            }
        }

        // Список замеров — стеклянная карточка (§1.8).
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassCard()
                .padding(MfSpace.s3),
            verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
        ) {
            Text("Замеры", style = MfText.titleMedium, modifier = Modifier.padding(top = MfSpace.s1))
            if (entries.isEmpty()) {
                Text(
                    "Журнал пуст.",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
            entries.forEach { e ->
                WeightEntryRow(e, onDelete = { onDelete(e) })
            }
        }
        // Хвост M5-4 (визуальная оценка / добор белка) — слот вызывающего,
        // до нижнего паддинга под FAB.
        tailSection?.invoke()
        Spacer(Modifier.height(MfSpace.s6))
    }
}

/**
 * График окна: факт — сплошная primary 2dp + точки; EMA — пунктир
 * stepsAccent 2dp (§8.7); цель — горизонталь outline с подписью «цель»
 * (текстом справа, холст текст не рисует). Высота — токен ringD (168).
 */
@Composable
private fun WeightChart(series: WeightTrend.Series, modifier: Modifier = Modifier) {
    val palette = LocalMfPalette.current
    val fact = Color(palette.primary)
    val emaColor = Color(palette.stepsAccent)
    val goalColor = Color(palette.outline)
    val gridColor = Color(palette.outlineVariant)
    // Доля y-цели от высоты (для текстовой подписи «цель»): та же математика
    // масштаба, что в Canvas (мин/макс данных ±8 %), вычислена ДО рисования —
    // запись в state из draw-фазы запрещена.
    val goalFrac: Float? = series.goalKg?.let { g ->
        if (series.weights.isEmpty()) null
        else {
            val all = series.weights + g
            var minV = all.min()
            var maxV = all.max()
            val pad = ((maxV - minV) * 0.08).coerceAtLeast(0.5)
            minV -= pad
            maxV += pad
            ((maxV - g) / (maxV - minV)).toFloat().coerceIn(0f, 1f)
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(MfSize.ringD),
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
            val pts = series.weights
            if (pts.isEmpty()) return@Canvas
            var minV = pts.min()
            var maxV = pts.max()
            series.goalKg?.let {
                minV = minOf(minV, it)
                maxV = maxOf(maxV, it)
            }
            val pad = ((maxV - minV) * 0.08).coerceAtLeast(0.5)
            minV -= pad
            maxV += pad
            val n = pts.size
            fun x(i: Int): Float = if (n == 1) size.width / 2f else size.width * i / (n - 1)
            fun y(v: Double): Float = ((maxV - v) / (maxV - minV) * size.height).toFloat()

            series.goalKg?.let { g ->
                drawLine(goalColor, Offset(0f, y(g)), Offset(size.width, y(g)), 2.dp.toPx())
            }
            val factPath = Path()
            pts.forEachIndexed { i, v ->
                if (i == 0) factPath.moveTo(x(i), y(v)) else factPath.lineTo(x(i), y(v))
            }
            drawPath(factPath, fact, style = Stroke(width = 2.dp.toPx()))
            val emaPath = Path()
            series.ema.forEachIndexed { i, v ->
                if (i == 0) emaPath.moveTo(x(i), y(v)) else emaPath.lineTo(x(i), y(v))
            }
            drawPath(
                emaPath,
                emaColor,
                style = Stroke(
                    width = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                ),
            )
            pts.forEachIndexed { i, v ->
                drawCircle(fact, radius = 3.dp.toPx(), center = Offset(x(i), y(v)))
            }
            drawLine(
                gridColor,
                Offset(0f, size.height - 1f),
                Offset(size.width, size.height - 1f),
                MfSize.divider.toPx(),
            )
        }
        goalFrac?.let { frac ->
            Text(
                "цель",
                style = MfText.labelInline,
                color = Color(palette.outline),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = (MfSize.ringD * frac).coerceIn(0.dp, MfSize.ringD - 16.dp)),
            )
        }
    }
}

/** Строка журнала: дата (ru) + источник; вес; справа крест удаления (хит 48). */
@Composable
private fun WeightEntryRow(e: WeightTrend.Entry, onDelete: (WeightTrend.Entry) -> Unit) {
    val palette = LocalMfPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MfSize.rowListMin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(fmtDay(e.day), style = MfText.bodyLarge)
            Text(
                sourceLabel(e.source),
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }
        Text(fmtKg(e.weightKg), style = MfText.numberTable)
        // Кнопка «Удалить» — текстовая (как в «Мои товары»): корзины в паке
        // глифов нет, Material-векторы из UI убраны (доктрина декабря 2026).
        TextButton(
            onClick = { onDelete(e) },
            modifier = Modifier.size(MfSize.hitMin),
        ) {
            Text(
                "Удалить",
                style = MfText.labelLarge,
                color = Color(palette.onSurfaceVariant),
            )
        }
    }
}

private fun sourceLabel(source: String): String = when (source) {
    "manual" -> "внесено вручную"
    "hc" -> "Health Connect"
    "zip" -> "импорт из файла"
    else -> source
}

/** '78,5 кг' — русская запятая (доктрина русских строк). */
fun fmtKg(kg: Double): String =
    BodyAssess.round1(kg).toString().replace('.', ',') + " кг"

private val DAY_FMT = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ru"))

private fun fmtDay(day: String): String =
    runCatching { LocalDate.parse(day).format(DAY_FMT) }.getOrDefault(day)
