package ru.myfit.diary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import ru.myfit.model.MealType
import ru.myfit.nutrition.DayTotals
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfIcon
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.glassCard

/**
 * Экран дневника (ТЗ §9.1.1, UI-DOC §3.1): кольцо ккал (факт/норма), Б/Ж/У,
 * секции приёмов пищи. Ключ дня («сегодня», сутки 04:00) вычисляет вызывающий
 * через DayBoundary и передаёт итоги — экран не знает про часы.
 * Список записей и переход по дням наращиваются далее; «+» секции открывает
 * подбор (лист «+» по §3.1 — M3 далее).
 */

@Composable
fun DiaryScreen(
    totals: DayTotals,
    targetKcal: Double,
    modifier: Modifier = Modifier,
    onAddMeal: (MealType) -> Unit = {},
    // A-M4: вес — карточка дня (минимальная врезка §3.0): последний замер +
    // кнопка «Взвеситься» (диалог) + «График» (оверлей «Вес»). null — строка
    // не показывается (вызывающий ещё не поднял weight_log).
    lastWeightKg: Double? = null,
    onWeighIn: () -> Unit = {},
    onOpenWeight: () -> Unit = {},
    // Ярлык «Динамика» (CHARTS-DESIGN §5): тап ведёт в оверлей графиков (:app).
    onOpenTrends: () -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(MfSpace.s4),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Дневник", style = MfText.headline)
        Spacer(Modifier.height(MfSpace.s4))
        // §1.8 «стекло»: кольцо + Б/Ж/У — единый стеклянный блок.
        KcalRing(
            consumedKcal = totals.kcal,
            targetKcal = targetKcal,
            proteinG = totals.proteinG,
            fatG = totals.fatG,
            carbG = totals.carbG,
            modifier = Modifier
                .glassCard()
                .padding(MfSpace.s5),
        )
        // A-M4: строка веса под кольцом (тап уведомления weigh_in ведёт в
        // Дневник — кнопка «Взвеситься» достижима одним касанием).
        WeightDayRow(
            lastWeightKg = lastWeightKg,
            onWeighIn = onWeighIn,
            onOpenWeight = onOpenWeight,
        )
        // Ярлык «Динамика» (CHARTS-DESIGN §5): тап → оверлей графиков (:app).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MfSpace.s3)
                .glassCard()
                .heightIn(min = MfSize.rowListMin)
                .clickable(onClick = onOpenTrends)
                .padding(horizontal = MfSpace.s4, vertical = MfSpace.s2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
        ) {
            MfGlyph(
                glyph = MfGlyph.linechart,
                desc = "Динамика",
                size = MfIcon.bar,
                tint = Color(LocalMfPalette.current.onSurfaceVariant),
            )
            Column(Modifier.weight(1f)) {
                Text("Динамика", style = MfText.titleMedium)
                Text(
                    "Графики шагов, питания, сна и здоровья",
                    style = MfText.bodySmall,
                    color = Color(LocalMfPalette.current.onSurfaceVariant),
                )
            }
        }
        // §1.8 «воздух»: ритм секций увеличен (s6→s6+s2=s8 под первым блоком).
        Spacer(Modifier.height(MfSpace.s8))
        MealSection(MealType.BREAKFAST, kcal = 0.0, isEmpty = true, onAdd = { onAddMeal(MealType.BREAKFAST) })
        MealSection(MealType.LUNCH, kcal = 0.0, isEmpty = true, onAdd = { onAddMeal(MealType.LUNCH) })
        MealSection(MealType.DINNER, kcal = 0.0, isEmpty = true, onAdd = { onAddMeal(MealType.DINNER) })
        MealSection(MealType.SNACK, kcal = 0.0, isEmpty = true, onAdd = { onAddMeal(MealType.SNACK) })
        // §3.1: нижний spacer 32 над панелью навигации (Scaffold-паддинг уже
        // учитывает панель + navigationBars inset — это дыхалка над ней).
        Spacer(Modifier.height(MfSpace.s8))
    }
}

/**
 * Кольцо ккал (UI-DOC §2.1): диаметр `ringD=168`, трек/факт stroke `ringStroke=14`,
 * цвета дуги из палитры по зонам: ≤80 % нормы → `kcalGood`, 80–100 % → `kcalWarning`,
 * >100 % → `kcalOver` + внешняя дуга перерасхода `ringOverStroke` (отступ 4dp,
 * угол ≤330°) и чип «+N ккал» overContainer. Центр: факт / «из N ккал» / остаток.
 */
@Composable
fun KcalRing(
    consumedKcal: Double,
    targetKcal: Double,
    proteinG: Double,
    fatG: Double,
    carbG: Double,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    val track = Color(palette.ringTrack)
    val ratio = if (targetKcal > 0) consumedKcal / targetKcal else 0.0
    val progress = when {
        ratio <= 0.8 -> Color(palette.kcalGood)
        ratio <= 1.0 -> Color(palette.kcalWarning)
        else -> Color(palette.kcalOver)
    }
    val fraction = ratio.toFloat().coerceIn(0f, 1f)
    val overFraction = ((ratio - 1.0).toFloat()).coerceIn(0f, 330f / 360f)
    val label = "Съедено ${consumedKcal.toInt()} ккал из ${targetKcal.toInt()}, " +
        (if (consumedKcal > targetKcal) "перерасход ${(consumedKcal - targetKcal).toInt()}"
        else "остаток ${(targetKcal - consumedKcal).toInt()}")
    // §2.1: кольцо 168 + под ним полоса Б/Ж/У (тот же блок, отступ s4 по §3.1).
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
    Box(
        modifier = Modifier
            .size(MfSize.ringD)
            .clearAndSetSemantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = MfSize.ringStroke.toPx()
            val overStroke = MfSize.ringOverStroke.toPx()
            val overGap = MfSpace.s1.toPx()
            // Основной круг вставляем так, чтобы внешняя дуга перерасхода влезла в canvas.
            val inset = stroke / 2f + overGap + overStroke
            val d = size.width - inset * 2f
            val topLeft = Offset(inset, inset)
            drawArc(
                color = track,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
                size = Size(d, d),
                topLeft = topLeft,
            )
            drawArc(
                color = progress,
                startAngle = -90f,
                sweepAngle = 360f * fraction,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
                size = Size(d, d),
                topLeft = topLeft,
            )
            if (overFraction > 0f) {
                // Внешняя дуга: центр линии на radius = size/2 − overStroke/2,
                // внутренний край — через overGap от внешнего края основной дуги.
                val od = size.width - overStroke
                val outerTop = overStroke / 2f
                drawArc(
                    color = Color(palette.kcalOver),
                    startAngle = -90f,
                    sweepAngle = 360f * overFraction,
                    useCenter = false,
                    style = Stroke(width = overStroke, cap = StrokeCap.Round),
                    size = Size(od, od),
                    topLeft = Offset(outerTop, outerTop),
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            // Внутренний отступ центра кольца: текст не впритык к дуге (§2.1).
            modifier = Modifier.padding(horizontal = MfSpace.s4),
        ) {
            Text("${consumedKcal.toInt()}", style = MfText.displayNumber)
            Text("из ${targetKcal.toInt()} ккал", style = MfText.bodySmall)
            Spacer(Modifier.height(MfSpace.s1))
            when {
                consumedKcal > targetKcal -> Text(
                    "перерасход ${(consumedKcal - targetKcal).toInt()}",
                    style = MfText.numberSmall,
                    color = Color(palette.kcalOver),
                )
                else -> Text(
                    "осталось ${(targetKcal - consumedKcal).toInt()}",
                    style = MfText.numberSmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
            if (overFraction > 0f) {
                Spacer(Modifier.height(MfSpace.s1))
                Text(
                    text = "+${(consumedKcal - targetKcal).toInt()} ккал",
                    style = MfText.labelMedium,
                    color = Color(palette.onOverContainer),
                    modifier = Modifier
                        .height(MfSize.badgeH)
                        .background(Color(palette.overContainer), MfRadius.pill)
                        .padding(horizontal = MfSpace.s2),
                )
            }
        }
    }
    // Б/Ж/У — полоса под кольцом (§2.1), а не в центре: в центре строка
    // пересекала дугу (дефект живого скриншота).
    Spacer(Modifier.height(MfSpace.s4))
    Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
        MacroLabel("Б", proteinG)
        MacroLabel("Ж", fatG)
        MacroLabel("У", carbG)
    }
    }
}

@Composable
private fun MacroLabel(letter: String, grams: Double) {
    Text(
        text = "$letter ${grams.toInt()} г",
        style = MfText.labelInline,
        color = Color(LocalMfPalette.current.onSurfaceVariant),
    )
}

/**
 * Секция приёма пищи: заголовок + итог ккал + «+» (хит 48; ТЗ §3.1 — лист
 * «Частые»/поиск/скан/ручной подключается M3 далее, здесь открывает подбор).
 */
@Composable
fun MealSection(
    meal: MealType,
    kcal: Double,
    isEmpty: Boolean,
    onAdd: () -> Unit = {},
) {
    val palette = LocalMfPalette.current
    // §1.8 «стекло + воздух»: стеклянная подложка (glassCard) вместо Card с
    // бордером; межсекционный отступ s1→s3 (+s2), внутренние паддинги +s1.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = MfSpace.s3)
            .glassCard(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // rowListMin сохранён: глиф 24dp в хит-слоте ≤48 не расширяет
                // карточку (§5.2 — минимум высоты строки уже выполняется).
                .heightIn(min = MfSize.rowListMin)
                .padding(horizontal = MfSpace.s4, vertical = MfSpace.s2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
        ) {
            // Ведущий глиф приёма пищи (ui2_*): 24dp, tint onSurfaceVariant.
            MfGlyph(
                glyph = MealGlyphs.of(meal),
                desc = meal.labelRu,
                size = MfIcon.bar,
                tint = Color(palette.onSurfaceVariant),
            )
            Column(Modifier.weight(1f)) {
                Text(meal.labelRu, style = MfText.titleMedium)
                if (isEmpty) {
                    Text(
                        "Пусто",
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
            }
            Text("${kcal.toInt()} ккал", style = MfText.titleMedium, textAlign = TextAlign.End)
            IconButton(onClick = onAdd, modifier = Modifier.size(MfSize.iconBtnHit)) {
                MfGlyph(
                    glyph = MfGlyph.plus,
                    desc = "Добавить в «${meal.labelRu}»",
                    size = MfIcon.bar,
                    tint = Color(palette.primary),
                )
            }
        }
    }
}

/** Ведущие глифы секций приёмов пищи (пак ui2_*): по смыслу блюда. */
private object MealGlyphs {
    fun of(meal: MealType): Int = when (meal) {
        MealType.BREAKFAST -> MfGlyph.egg
        MealType.LUNCH -> MfGlyph.salad
        MealType.DINNER -> MfGlyph.steak
        MealType.SNACK -> MfGlyph.apple
    }
}

/**
 * Строка веса в карточке дня (A-M4, минимальная врезка §3.0): глиф scale +
 * последний замер («Вес не записан» при пустом журнале), кнопка «Взвеситься»
 * (диалог) и «График» (оверлей «Вес»). Хит-зоны кнопок ≥48 (btnHit).
 */
@Composable
fun WeightDayRow(
    lastWeightKg: Double?,
    onWeighIn: () -> Unit,
    onOpenWeight: () -> Unit,
) {
    val palette = LocalMfPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MfSpace.s3)
            .glassCard()
            .heightIn(min = MfSize.rowListMin)
            .padding(horizontal = MfSpace.s4, vertical = MfSpace.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        MfGlyph(
            glyph = MfGlyph.scale,
            desc = "Вес",
            size = MfIcon.bar,
            tint = Color(palette.onSurfaceVariant),
        )
        Column(Modifier.weight(1f)) {
            Text("Вес", style = MfText.titleMedium)
            Text(
                lastWeightKg?.let {
                    "Последний замер: " +
                        ru.myfit.nutrition.BodyAssess.round1(it)
                            .toString().replace('.', ',') + " кг"
                } ?: "Вес не записан",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }
        TextButton(
            onClick = onWeighIn,
            modifier = Modifier.heightIn(min = MfSize.btnHit),
        ) { Text("Взвеситься") }
        TextButton(
            onClick = onOpenWeight,
            modifier = Modifier.heightIn(min = MfSize.btnHit),
        ) { Text("График") }
    }
}