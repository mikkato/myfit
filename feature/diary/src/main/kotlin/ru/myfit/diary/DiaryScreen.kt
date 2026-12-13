package ru.myfit.diary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.myfit.model.MealType
import ru.myfit.nutrition.DayTotals
import ru.myfit.ui.MfText

/**
 * Экран дневника (ТЗ §9.1.1, M1 — placeholder-каркас): кольцо ккал (факт/норма),
 * Б/Ж/У, секции приёмов пищи, пустой список. Список записей, «+», swipe-удаление
 * и переход по дням наращиваются в M1 далее; здесь — стабильные API-компоненты.
 */

@Composable
fun DiaryScreen(
    totals: DayTotals = DayTotals.Zero,
    targetKcal: Double = 2000.0,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Дневник", style = MfText.headlineMedium)
        Spacer(Modifier.height(16.dp))
        KcalRing(
            consumedKcal = totals.kcal,
            targetKcal = targetKcal,
            proteinG = totals.proteinG,
            fatG = totals.fatG,
            carbG = totals.carbG,
        )
        Spacer(Modifier.height(24.dp))
        MealSection(MealType.BREAKFAST, kcal = 0.0, isEmpty = true)
        MealSection(MealType.LUNCH, kcal = 0.0, isEmpty = true)
        MealSection(MealType.DINNER, kcal = 0.0, isEmpty = true)
        MealSection(MealType.SNACK, kcal = 0.0, isEmpty = true)
    }
}

/** Кольцо ккал: факт поверх нормы + подпись «факт/норма» и Б/Ж/У (ТЗ §9.1.1). */
@Composable
fun KcalRing(
    consumedKcal: Double,
    targetKcal: Double,
    proteinG: Double,
    fatG: Double,
    carbG: Double,
    modifier: Modifier = Modifier,
) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val progress = MaterialTheme.colorScheme.primary
    val fraction = if (targetKcal > 0) (consumedKcal / targetKcal).toFloat().coerceIn(0f, 1f) else 0f
    Box(modifier = modifier.size(180.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 18.dp.toPx()
            drawArc(
                color = track,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
                size = Size(size.width - stroke, size.height - stroke),
                topLeft = Offset(stroke / 2, stroke / 2),
            )
            drawArc(
                color = progress,
                startAngle = -90f,
                sweepAngle = 360f * fraction,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
                size = Size(size.width - stroke, size.height - stroke),
                topLeft = Offset(stroke / 2, stroke / 2),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${consumedKcal.toInt()}", style = MfText.displaySmall)
            Text("из ${targetKcal.toInt()} ккал", style = MfText.bodySmall)
            Spacer(Modifier.height(4.dp))
            Row {
                MacroLabel("Б", proteinG)
                Spacer(Modifier.width(8.dp))
                MacroLabel("Ж", fatG)
                Spacer(Modifier.width(8.dp))
                MacroLabel("У", carbG)
            }
        }
    }
}

@Composable
private fun MacroLabel(letter: String, grams: Double) {
    Text(
        text = "$letter ${grams.toInt()} г",
        style = MfText.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Секция приёма пищи: заголовок + итог ккал; M1 — пустое состояние. */
@Composable
fun MealSection(meal: MealType, kcal: Double, isEmpty: Boolean) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(meal.labelRu, style = MfText.titleMedium)
                if (isEmpty) {
                    Text("Пусто", style = MfText.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text("${kcal.toInt()} ккал", style = MfText.titleMedium, textAlign = TextAlign.End)
        }
    }
}
