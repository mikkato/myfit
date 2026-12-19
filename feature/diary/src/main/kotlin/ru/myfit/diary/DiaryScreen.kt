package ru.myfit.diary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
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
import ru.myfit.ui.glassIconPlaque

/**
 * Экран дневника (ТЗ §9.1.1, UI-DOC §3.1): шапка-дашборд — приветствие с
 * именем акцентом, кольцо ккал (факт/норма, KcalRing сохранён), макросы тремя
 * цветными линейными барами (правка владельца 13.12), четыре плитки активности
 * (шаги/дистанция/активные ккал/пульс покоя), карточка «Шаги за неделю» со
 * столбчатой диаграммой 7 дней, нижний ряд «Вода» (water_log, «+250 мл») и
 * «Приёмы пищи» сеткой 2x2 с ккал по типам. Ниже — строка веса, «Динамика»
 * и секции приёмов пищи (не тронуты).
 * Ключ дня («сегодня», сутки 04:00) вычисляет вызывающий через DayBoundary и
 * передаёт итоги — экран не знает про часы; приветствие — по wall-clock-часу
 * (два разных часа, research §7). Дату не рисуем — её показывает топ-бар
 * родителя (MainScreen), дублирование запрещено правкой 13.12.
 *
 * Ряд чипов-пончиков MfDonutChip и плашки Скан/Подбор/Взвеситься/Динамика из
 * шапки убраны (дубли входов: FAB скана, «Взвеситься» в строке веса,
 * «Динамика» карточкой ниже). onScan/onLookup оставлены с дефолтами — сигнатура
 * вызова из MainScreen не должна ломаться.
 */

@Composable
fun DiaryScreen(
    totals: DayTotals,
    targetKcal: Double,
    modifier: Modifier = Modifier,
    // Имя владельца из профиля — для персонализированного приветствия (13.12).
    displayName: String? = null,
    onAddMeal: (MealType) -> Unit = {},
    // A-M4: вес — карточка дня (минимальная врезка §3.0): последний замер +
    // кнопка «Взвеситься» (диалог) + «График» (оверлей «Вес»). null — строка
    // не показывается (вызывающий ещё не поднял weight_log).
    lastWeightKg: Double? = null,
    onWeighIn: () -> Unit = {},
    onOpenWeight: () -> Unit = {},
    // Ярлык «Динамика» (CHARTS-DESIGN §5): тап ведёт в оверлей графиков (:app).
    onOpenTrends: () -> Unit = {},
    // ── AMENDMENTS-V1.3 A (шапка-дашборд): нормы Б/Ж/У целиком (раньше в
    // экран обрезалось только targetKcal; <= 0 — норма не загружена, бар
    // честно показывает факт без доли от нормы). ─────────────────────────────
    targetProteinG: Double = 0.0,
    targetFatG: Double = 0.0,
    targetCarbG: Double = 0.0,
    // Шаги просматриваемого дня (steps_daily одним днём, TrendRepository):
    // null — строки нет в БД/репозиторий не поднял — плитка рисует «—»
    // (врать про ноль нельзя, research §3 «дыра C-4»).
    stepsOfDay: Int? = null,
    // Источник шагов дня подписью под плиткой не дублируем (данные «дыр»
    // остаётся доступным вызывающему); параметр сохранён для совместимости.
    stepsSource: String? = null,
    stepGoal: Int = DiaryScreenLogic.STEP_GOAL,
    // Карточки доступа (Скан/Подбор) из шапки убраны правкой 13.12 — колбэки
    // сохранены с дефолтами, вызов MainScreen компилируется без изменений.
    onScan: () -> Unit = {},
    onLookup: () -> Unit = {},
    // ── Дашборд 13.12 (новые параметры, все с дефолтами) ─────────────────────
    // Дистанция/активные ккал дня (steps_daily.distance_m / active_kcal —
    // REAL, почти всегда NULL): null → «—», никогда не 0.
    distanceM: Int? = null,
    activeKcal: Int? = null,
    // Пульс ПОКОЯ дня (vitals_daily.resting_hr): null → «—».
    restingHr: Int? = null,
    // 7 дней от просматриваемого дня включительно (шаги|null — null = дыра,
    // рисуется заглушкой, не нулём).
    weekSteps: List<Pair<String, Int?>> = emptyList(),
    // Вода дня, мл (WaterRepository.mlFor): null — данные не подняты → «—».
    waterMl: Int? = null,
    onAddWater: () -> Unit = {},
    // Правка 14.12: «−250 мл» (addMl(-250), пол 0) и точный объём (setMl).
    onRemoveWater: () -> Unit = {},
    onSetWaterMl: (Int) -> Unit = {},
    // Ккал по типам приёмов пищи дня (DiaryRepository.mealTotalsByType):
    // отсутствующий тип рисуется «—».
    mealTotals: Map<MealType, Double> = emptyMap(),
    // Баннер над контентом (Бюджет ИИ 80 %, research token-budget ux FROZEN 2):
    // null — слота нет. Слот рисует сам плашку (MfWarnPlate) — экран не знает,
    // о чём баннер.
    topBanner: (@Composable () -> Unit)? = null,
    // Поправки владельца 17.12: вход в оверлеи «Дневной рацион» и
    // «ИИ-анализ рациона» (карточки под «Динамикой»; дефолты — вызовы
    // тестов/хостов не ломаются).
    onOpenRation: () -> Unit = {},
    onOpenAiAnalysis: () -> Unit = {},
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxSize()
            // Родитель (MainScreen) контент Scaffold'а в скролл не оборачивает —
            // экран скроллится сам (дашборд 13.12 стал выше экрана).
            .verticalScroll(rememberScrollState())
            .padding(MfSpace.s4)
            // Под плавающим FAB/навбаром — пустой слот, чтобы последний
            // блок не прятался под ними (дашборд скроллится целиком).
            .padding(bottom = MfSize.scrollBottomFab),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 0) Баннер над контентом (Бюджет ИИ 80 % и пр.) — слот родителя.
        topBanner?.invoke()
        // a) Приветствие: имя акцентом (первичный, жирный) в AnnotatedString;
        // без имени — прежнее greetingForHour по wall-clock-часу (не по ключу
        // дня DayBoundary); дату не дублируем — её рисует топ-бар родителя.
        val name = displayName?.trim()?.takeIf { it.isNotEmpty() }
        if (name != null) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = Color(palette.onSurface))) {
                        append("Привет, ")
                    }
                    withStyle(
                        SpanStyle(color = Color(palette.primary), fontWeight = FontWeight.Bold),
                    ) {
                        append(name)
                    }
                },
                style = MfText.headline,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text(
                DiaryScreenLogic.greetingForHour(java.time.LocalTime.now().hour),
                style = MfText.headline,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(MfSpace.s4))
        // b/c) Герой-блок (компакт, владелец 14.12): ОДНА glassCard — слева
        // кольцо ккал, справа от него бары Б/Ж/У. Прежние варианты (две
        // карточки 13.12; кольцо над барами 14.12-утро) отменены; состав
        // компонентов тот же — KcalRing + MacroBarRow.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .glassCard()
                .padding(MfSpace.s4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s4),
        ) {
            KcalRing(
                consumedKcal = totals.kcal,
                targetKcal = targetKcal,
                proteinG = totals.proteinG,
                fatG = totals.fatG,
                carbG = totals.carbG,
            )
            MacroBarRow(
                totals = totals,
                targetProteinG = targetProteinG,
                targetFatG = targetFatG,
                targetCarbG = targetCarbG,
                modifier = Modifier.weight(1f),
            )
        }
        // d) Плитки активности — четыре равных glassCard-плитки
        // (IntrinsicSize.Min + fillMaxHeight: перенос подписи «Активные ккал»
        //  не делал ряд ступенькой — выравнивание по самой высокой плитке).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(top = MfSpace.s3),
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
        ) {
            ActivityTile(
                label = "Шаги",
                glyph = MfGlyph.steps,
                value = stepsOfDay?.let { DiaryScreenLogic.formatIntRu(it) } ?: "—",
                modifier = Modifier.weight(1f),
            )
            ActivityTile(
                label = "Дистанция",
                glyph = MfGlyph.mappin,
                value = DiaryScreenLogic.formatKmRu(distanceM),
                modifier = Modifier.weight(1f),
            )
            ActivityTile(
                label = "Активные ккал",
                glyph = MfGlyph.flame,
                value = activeKcal?.let { DiaryScreenLogic.formatIntRu(it) } ?: "—",
                modifier = Modifier.weight(1f),
            )
            // resting_hr — пульс ПОКОЯ, так и подписываем (честно).
            ActivityTile(
                label = "Пульс покоя",
                glyph = MfGlyph.heartEcg,
                value = restingHr?.let { DiaryScreenLogic.formatIntRu(it) } ?: "—",
                modifier = Modifier.weight(1f),
            )
        }
        // e) «Шаги за неделю» — столбчатая диаграмма 7 дней (пустой список —
        // карточки нет: врать про пустую неделю нельзя).
        if (weekSteps.isNotEmpty()) {
            WeekStepsCard(
                weekSteps = weekSteps,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MfSpace.s3),
            )
        }
        // f/g) «Приёмы пищи» — 4 ОТДЕЛЬНЫЕ карточки 2x2 с визуальным
        // разделением (правка владельца 17.12): каждая со своей стеклянной
        // карточкой, без кругляша «+»; тап по карточке — ввод продуктов;
        // ккал показывается только когда по приёму есть записи.
        Text(
            "Приёмы пищи",
            style = MfText.titleMedium,
            // Аудит-рой 17.12: fillMaxWidth — заголовок слева, как остальные
            // секции (иначе центрировался родительским Column), + нижний зазор.
            modifier = Modifier.fillMaxWidth().padding(top = MfSpace.s3, bottom = MfSpace.s1),
        )
        MealGridRows(mealTotals = mealTotals, onAddMeal = onAddMeal)
        // Ряд «Вода» + «Вес» (правка 17.12): вода — половина ширины, вес —
        // отдельная сущность рядом (прежняя строка веса под дашбордом
        // переехала в этот ряд; тап уведомления weigh_in по-прежнему в Дневник).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(top = MfSpace.s3),
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
        ) {
            WaterCard(
                waterMl = waterMl,
                onAddWater = onAddWater,
                onRemoveWater = onRemoveWater,
                onSetWaterMl = onSetWaterMl,
                modifier = Modifier.weight(1f),
            )
            WeightDayCard(
                lastWeightKg = lastWeightKg,
                onWeighIn = onWeighIn,
                onOpenWeight = onOpenWeight,
                modifier = Modifier.weight(1f),
            )
        }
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
        // Поправки владельца 17.12: под «Динамикой» — два равноширинных входа
        // стеклянными плашками (glassIconPlaque, §1.8 — прецедент навбара):
        // «Дневной рацион» (plate) и «ИИ-анализ» (sparkles).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(top = MfSpace.s3),
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
        ) {
            RationEntryCard(
                title = "Дневной рацион",
                subtitle = "Записи дня, правка и удаление",
                glyph = MfGlyph.plate,
                onClick = onOpenRation,
                modifier = Modifier.weight(1f),
            )
            RationEntryCard(
                title = "ИИ-анализ",
                subtitle = "Разбор рациона от модели",
                glyph = MfGlyph.sparkles,
                onClick = onOpenAiAnalysis,
                modifier = Modifier.weight(1f),
            )
        }
        // Дубли приёмов пищи убраны (аудит 13.12): сетка «Приёмы пищи» выше —
        // канонический вход «+» и итога по типам; прежние MealSection-карточки
        // были заглушками (kcal/isEmpty захардкожены) и только плодили второй
        // стиль «+». Сама @Composable MealSection оставлена — её рисует хост,
        // когда подключит настоящий список записей (ТЗ §3.1, M-волна далее).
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
            Text("из ${targetKcal.toInt()} ккал", style = MfText.bodySmall, maxLines = 1)
            Spacer(Modifier.height(MfSpace.s1))
            when {
                consumedKcal > targetKcal -> Text(
                    "перерасход ${(consumedKcal - targetKcal).toInt()}",
                    style = MfText.numberSmall,
                    color = Color(palette.kcalOver),
                    // Аудит-рой 17.12: в кольце 168dp перенос лез на дугу.
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                else -> Text(
                    "осталось ${(targetKcal - consumedKcal).toInt()}",
                    style = MfText.numberSmall,
                    color = Color(palette.onSurfaceVariant),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
    // Б/Ж/У внутри KcalRing не дублируются (правка 13.12): полосу макросов
    // рисует MacroBarRow — с 14.12 в этой же glassCard (объединённый герой,
    // UI-DOC §2.1 «тот же блок»), см. DiaryScreen b/c.
    }
}

/**
 * Макросы — три строки-бара (правка владельца 13.12 вместо чипов-пончиков):
 * глиф в скруглённом квадрате surfaceContainer + подпись «факт / норма г» +
 * линейный бар. Триада цветов — роли палитры макросов §1.1 (FD-4:
 * Б-синий/Ж-янтарь/У-фиолетовый). Перерасход: бар целиком + число акцентом
 * kcalOver. target <= 0 (норма не загружена) — доля не рисуется, факт честно.
 */
@Composable
private fun MacroBarRow(
    totals: DayTotals,
    targetProteinG: Double,
    targetFatG: Double,
    targetCarbG: Double,
    modifier: Modifier = Modifier,
) {
    // Компакт-ряд 14.12 (кольцо слева, бары справа): колонка узкая, поэтому
    // числа — numberSmall (13 tabular) и всё в одну строку; иначе «Углеводы»
    // с «217 / 240 г» рвались на две.
    Column(modifier, verticalArrangement = Arrangement.spacedBy(MfSpace.s3)) {
        MacroBar("Белки", MfGlyph.egg, totals.proteinG, targetProteinG,
            barColor = Color(LocalMfPalette.current.protein))
        MacroBar("Жиры", MfGlyph.flame, totals.fatG, targetFatG,
            barColor = Color(LocalMfPalette.current.fat))
        MacroBar("Углеводы", MfGlyph.bread, totals.carbG, targetCarbG,
            barColor = Color(LocalMfPalette.current.carbs))
    }
}

@Composable
private fun MacroBar(
    label: String,
    glyph: Int,
    actualG: Double,
    targetG: Double,
    barColor: Color,
) {
    val palette = LocalMfPalette.current
    val over = targetG > 0.0 && actualG > targetG
    val fraction = if (targetG > 0.0) (actualG / targetG).toFloat().coerceIn(0f, 1f) else 0f
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Box(
            modifier = Modifier
                .size(MfSize.tabIcon + 8.dp)
                .clip(MfRadius.shapeSm)
                .background(Color(palette.surfaceContainer)),
            contentAlignment = Alignment.Center,
        ) {
            MfGlyph(
                glyph = glyph,
                desc = label,
                size = MfIcon.inline,
                tint = barColor,
            )
        }
        Column(Modifier.weight(1f)) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    label,
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (targetG > 0.0) {
                        "${actualG.toInt()} / ${targetG.toInt()} г"
                    } else {
                        "${actualG.toInt()} г"
                    },
                    style = MfText.numberSmall,
                    maxLines = 1,
                    color = if (over) Color(palette.kcalOver) else Color(palette.onSurface),
                )
            }
            Spacer(Modifier.height(MfSpace.s1))
            // Линейный бар 6dp: трек surfaceContainer, заполнение — роль макроса.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(palette.surfaceContainer)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction)
                        .background(barColor),
                )
            }
        }
    }
}

/**
 * Плитка активности дашборда: глиф сверху, подпись снизу, число titleMedium.
 * null-данные рисует вызывающий как «—» (дыра ≠ ноль, research §3 «дыра C-4»).
 */
@Composable
private fun ActivityTile(
    label: String,
    glyph: Int,
    value: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxHeight()
            .heightIn(min = MfSize.hitMin)
            .glassCard()
            .padding(vertical = MfSpace.s2, horizontal = MfSpace.s1),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
    ) {
        MfGlyph(
            glyph = glyph,
            desc = label,
            size = MfIcon.bar,
            tint = Color(palette.primary),
        )
        Text(
            text = value,
            style = MfText.titleMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MfText.bodySmall,
            color = Color(palette.onSurfaceVariant),
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

/**
 * «Шаги за неделю» (13.12): столбчатая диаграмма 7 дней. Высота столбца —
 * доля от максимума недели; отсутствующий/нулевой день — заглушка 4dp
 * surfaceContainer (дыра, не ноль). Итог недели справа в заголовке.
 */
@Composable
private fun WeekStepsCard(
    weekSteps: List<Pair<String, Int?>>,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    val maxSteps = weekSteps.mapNotNull { it.second }.maxOrNull() ?: 0
    val sum = weekSteps.mapNotNull { it.second }.sum()
    Column(
        modifier = modifier
            .glassCard()
            .padding(MfSpace.s4),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MfGlyph(
                glyph = MfGlyph.barchart,
                desc = "Шаги за неделю",
                size = MfIcon.bar,
                tint = Color(palette.onSurfaceVariant),
            )
            Spacer(Modifier.size(MfSpace.s2))
            Text(
                "Шаги за неделю",
                style = MfText.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                DiaryScreenLogic.formatIntRu(sum),
                style = MfText.bodyMedium,
                color = Color(palette.onSurfaceVariant),
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(MfSpace.s3))
        Row(modifier = Modifier.fillMaxWidth()) {
            weekSteps.forEach { (day, steps) ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(72.dp),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        val fraction =
                            if (maxSteps > 0 && steps != null) {
                                (steps.toFloat() / maxSteps).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                        if (steps != null && steps > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = MfSpace.s1)
                                    .fillMaxHeight(fraction)
                                    .clip(RoundedCornerShape(topStart = MfRadius.xs, topEnd = MfRadius.xs))
                                    .background(Color(palette.primary)),
                            )
                        } else {
                            // Дыра (нет строки дня) или реальный ноль — заглушка.
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = MfSpace.s1)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(topStart = MfRadius.xs, topEnd = MfRadius.xs))
                                    .background(Color(palette.surfaceContainer)),
                            )
                        }
                    }
                    Spacer(Modifier.height(MfSpace.s1))
                    Text(
                        DiaryScreenLogic.formatWeekdayRu(day),
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/**
 * Карточка «Вода» (13.12): факт/цель (waterTargetMl = 2 л константой, анкетные
 * water_cups — не суточная цель, игнорируются), линейный бар primary и чип
 * «+250 мл» (хит ≥ hitMin). waterMl null — «—» (данные не подняты, не врём).
 *
 * Правка 14.12 (очередь handoff «Вода»): рядом минус-тап «−250 мл» (пол — 0)
 * и долгий тап по чипу — ввод произвольного объёма (сохраняет setMl).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun WaterCard(
    waterMl: Int?,
    onAddWater: () -> Unit,
    onRemoveWater: () -> Unit = {},
    onSetWaterMl: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    val target = DiaryScreenLogic.WATER_TARGET_ML
    var customOpen by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }
    val fraction = if (waterMl != null && target > 0) {
        (waterMl.toFloat() / target).coerceIn(0f, 1f)
    } else {
        0f
    }
    Column(
        modifier = modifier
            .fillMaxHeight()
            .glassCard()
            .padding(MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MfGlyph(
                glyph = MfGlyph.drop,
                desc = "Вода",
                size = MfIcon.bar,
                tint = Color(palette.primary),
            )
            Spacer(Modifier.size(MfSpace.s2))
            Text("Вода", style = MfText.titleMedium)
        }
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
            // Единица одна — мл (аудит 13.12: «250 мл / 2 л» смешивало мл и л;
            // formatMlRu округляет л до десятых и врал бы про 250 мл).
            Text(
                waterMl?.let { "${DiaryScreenLogic.formatIntRu(it)}${DiaryScreenLogic.NBSP}мл" } ?: "—",
                style = MfText.titleMedium,
                maxLines = 1,
            )
            Spacer(Modifier.size(MfSpace.s1))
            Text(
                "из ${DiaryScreenLogic.formatIntRu(target)}${DiaryScreenLogic.NBSP}мл",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
                // Аудит-рой 17.12: без weight/ellipsis на крупном шрифте резалось.
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(palette.surfaceContainer)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .background(Color(palette.primary)),
            )
        }
        // Ряд кнопок (правка 14.12, правка вида в тот же день): «−250»/«+250»
        // — равные половины строки, текст в одну строку (мл уже в цифрах
        // выше), центрирование; долгий тап «+250» — ввод точного объёма суток.
        // Унификация кнопок 14.12: форма pill, как у всех кнопок приложения
        // (UI-DOC §1.4).
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MfSize.hitMin)
                    .clip(MfRadius.pill)
                    .background(Color(palette.surfaceContainer))
                    .clickable(
                        enabled = (waterMl ?: 0) > 0,
                        onClick = onRemoveWater,
                    )
                    .semantics {
                        contentDescription = "Вычесть 250 миллилитров воды"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "−250",
                    style = MfText.labelInline,
                    maxLines = 1,
                    color = Color(palette.onSurfaceVariant)
                        .copy(alpha = if ((waterMl ?: 0) > 0) 1f else 0.38f),
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MfSize.hitMin)
                    .clip(MfRadius.pill)
                    .background(Color(palette.primaryContainer))
                    .combinedClickable(
                        onClick = onAddWater,
                        onLongClick = { customOpen = true },
                    )
                    .semantics {
                        contentDescription = "Добавить 250 миллилитров воды"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "+250",
                    style = MfText.labelInline,
                    maxLines = 1,
                    color = Color(palette.onPrimaryContainer),
                )
            }
        }
    }
    // Диалог точного объёма (долгий тап): поле + «Сохранить»/«Отмена».
    if (customOpen) {
        var text by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf((waterMl ?: 0).toString())
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { customOpen = false },
            title = { Text("Объём воды за день", style = MfText.titleMedium) },
            text = {
                androidx.compose.material3.OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.filter(Char::isDigit).take(5) },
                    label = { Text("мл") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                    ),
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        val ml = text.toIntOrNull()
                        if (ml != null) onSetWaterMl(ml.coerceIn(0, 20000))
                        customOpen = false
                    },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("Сохранить") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { customOpen = false },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("Отмена") }
            },
        )
    }
}

/**
 * «Приёмы пищи» — 4 ОТДЕЛЬНЫЕ карточки, сгруппированные 2x2 с визуальным
 * разделением (правка владельца 17.12): каждая ячейка — своя стеклянная
 * карточка (glassCard) с зазором, общей рамки-контейнера нет. Тап по карточке
 * — ввод продуктов для этого приёма; ккал подписывается только когда по приёму
 * уже есть записи (пустой приём — без строки ккал, «—» не врал бы о еде).
 */
@Composable
private fun MealGridRows(
    mealTotals: Map<MealType, Double>,
    onAddMeal: (MealType) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
        ) {
            MealCard(MealType.BREAKFAST, MfGlyph.egg, mealTotals, onAddMeal,
                modifier = Modifier.weight(1f))
            MealCard(MealType.LUNCH, MfGlyph.plate, mealTotals, onAddMeal,
                modifier = Modifier.weight(1f))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
        ) {
            MealCard(MealType.DINNER, MfGlyph.salad, mealTotals, onAddMeal,
                modifier = Modifier.weight(1f))
            MealCard(MealType.SNACK, MfGlyph.apple, mealTotals, onAddMeal,
                modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Карточка приёма пищи (правка 17.12): отдельная glassCard, крупная иконка
 * MfIcon.hero (40dp) сверху, подпись (titleSmall), ккал — только при наличии
 * записей. Кругляш «+» убран по указанию владельца; вся карточка — кнопка.
 */
@Composable
private fun MealCard(
    meal: MealType,
    glyph: Int,
    mealTotals: Map<MealType, Double>,
    onAddMeal: (MealType) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    val kcal = mealTotals[meal]
    Column(
        modifier = modifier
            .fillMaxHeight()
            .glassCard()
            .clip(MfRadius.shapeMd)
            .clickable(onClick = { onAddMeal(meal) })
            .padding(MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
        // Поправка владельца 17.12: содержимое карточки — по центру.
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MfGlyph(
            glyph = glyph,
            desc = meal.labelRu,
            size = MfIcon.hero,
            tint = Color(palette.primary),
        )
        Text(
            meal.labelRu,
            style = MfText.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (kcal != null) {
            Text(
                DiaryScreenLogic.mealKcalLabel(kcal),
                // Рой 19.12: табельные цифры для КБЖУ (принцип 10/FD-8).
                style = MfText.labelMedium.merge(ru.myfit.ui.MfType.tabularNums),
                color = Color(palette.onSurfaceVariant),
            )
        }
    }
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
    // Ритм карточек выровнен: единый зазор s2 (8) сверху, без двойного отступа.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MfSpace.s3)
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
            // Ведущий глиф приёма пищи (ui3_*): 24dp, tint onSurfaceVariant.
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
                        // Единое пустое состояние с сеткой «Приёмы пищи»
                        // (аудит 13.12): не «Пусто» вразнобой с «—».
                        "Пока не записано",
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
            }
            Text(
                DiaryScreenLogic.mealKcalLabel(kcal),
                style = MfText.titleMedium,
                textAlign = TextAlign.End,
            )
            // «+» в тех же кругляшах primaryContainer, что сетка «Приёмы
            // пищи» дашборда (унификация 13.12): хит-слот iconBtnHit,
            // визуал 28dp.
            IconButton(onClick = onAdd, modifier = Modifier.size(MfSize.iconBtnHit)) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(palette.primaryContainer)),
                    contentAlignment = Alignment.Center,
                ) {
                    MfGlyph(
                        glyph = MfGlyph.plus,
                        desc = "Добавить в «${meal.labelRu}»",
                        size = MfIcon.inline,
                        tint = Color(palette.onPrimaryContainer),
                    )
                }
            }
        }
    }
}

/** Ведущие глифы секций приёмов пищи (пак ui3_*): по смыслу блюда. */
private object MealGlyphs {
    fun of(meal: MealType): Int = when (meal) {
        MealType.BREAKFAST -> MfGlyph.egg
        MealType.LUNCH -> MfGlyph.salad
        MealType.DINNER -> MfGlyph.steak
        MealType.SNACK -> MfGlyph.apple
    }
}

/**
 * Карточка-вход под «Динамикой» (поправки владельца 17.12): glassCard с
 * плашкой glassIconPlaque (глиф 27dp на плашке 40dp — приём навбара §1.8) +
 * заголовок/подпись. Хит всей карточки ≥ rowListMin.
 */
@Composable
private fun RationEntryCard(
    title: String,
    subtitle: String,
    glyph: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Row(
        modifier = modifier
            .fillMaxHeight()
            .glassCard()
            .heightIn(min = MfSize.rowListMin)
            .clickable(onClick = onClick)
            .padding(horizontal = MfSpace.s3, vertical = MfSpace.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Box(
            modifier = Modifier
                .size(MfSize.avatarSize)
                .glassIconPlaque(plaque = MfSize.avatarSize),
            contentAlignment = Alignment.Center,
        ) {
            MfGlyph(
                glyph = glyph,
                desc = title,
                size = MfSize.tabIcon,
                tint = Color(palette.primary),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MfText.titleSmall, maxLines = 1)
            Text(
                subtitle,
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
                maxLines = 2,
            )
        }
    }
}

/**
 * Карточка «Вес» (правка владельца 17.12: вода — половина ширины, вес —
 * отдельная разделённая сущность в том же ряду): своя glassCard, глиф scale,
 * последний замер, вертикально две кнопки «Взвеситься» (диалог) и «График»
 * (оверлей «Вес»). Прежняя горизонтальная WeightDayRow убрана; тап
 * уведомления weigh_in по-прежнему ведёт в Дневник.
 */
@Composable
fun WeightDayCard(
    lastWeightKg: Double?,
    onWeighIn: () -> Unit,
    onOpenWeight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxHeight()
            .glassCard()
            .padding(MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MfGlyph(
                glyph = MfGlyph.scale,
                desc = "Вес",
                size = MfIcon.bar,
                tint = Color(palette.primary),
            )
            Spacer(Modifier.size(MfSpace.s2))
            Text("Вес", style = MfText.titleMedium)
        }
        Text(
            lastWeightKg?.let {
                "Последний замер: " +
                    ru.myfit.nutrition.BodyAssess.round1(it)
                        .toString().replace('.', ',') + " кг"
            } ?: "Вес не записан",
            style = MfText.bodySmall,
            color = Color(palette.onSurfaceVariant),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MfSize.hitMin)
                    .clip(MfRadius.pill)
                    .background(Color(palette.primaryContainer))
                    .clickable(onClick = onWeighIn),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Взвеситься",
                    style = MfText.labelInline,
                    maxLines = 1,
                    // Аудит-рой 17.12: полуширина + крупный шрифт — резалось.
                    overflow = TextOverflow.Ellipsis,
                    color = Color(palette.onPrimaryContainer),
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MfSize.hitMin)
                    .clip(MfRadius.pill)
                    .background(Color(palette.surfaceContainer))
                    .clickable(onClick = onOpenWeight),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "График",
                    style = MfText.labelInline,
                    maxLines = 1,
                    color = Color(palette.onSurfaceVariant),
                )
            }
        }
    }
}
