package ru.myfit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * М4.7 «Обзор прошлых дней»: выбор дня Дневника (диалог, без библиотек и
 * Material-икон — стрелки месяцев текстовые). Сетка 7 колодок (Пн–Вс), ячейки
 * хит ≥48dp, день «сегодня» (по DayBoundary-суткам — [todayKey]) подсвечен
 * рамкой, выбранный — плашкой primary. Даты future (после реальных суток)
 * недоступны. Русские подписи (§докурина локали).
 */
@Composable
fun DayPickerDialog(
    selectedDay: String?,
    todayKey: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalMfPalette.current
    val today = LocalDate.now()
    // Открытый месяц: выбранный день, иначе сегодня.
    var month by remember {
        mutableStateOf(
            YearMonth.from(
                runCatching { selectedDay?.let(LocalDate::parse) }.getOrNull() ?: today,
            ),
        )
    }
    val monthLabel = remember(month) {
        month.atDay(1).format(
            DateTimeFormatter.ofPattern("LLLL yyyy", Locale.forLanguageTag("ru")),
        ).replaceFirstChar { it.uppercase(Locale.forLanguageTag("ru")) }
    }
    Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        color = Color(palette.surface),
    ) {
        Column(modifier = Modifier.padding(MfSpace.s4)) {
            // Заголовок месяца + стрелки (текст, не иконки).
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { month = month.minusMonths(1) },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("‹", style = MfText.titleLarge) }
                Text(
                    monthLabel,
                    style = MfText.titleMedium,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                TextButton(
                    onClick = { if (month < YearMonth.from(today)) month = month.plusMonths(1) },
                    enabled = month < YearMonth.from(today),
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("›", style = MfText.titleLarge) }
            }
            // Дни недели (Пн–Вс).
            Row(Modifier.fillMaxWidth()) {
                for (d in 0 until 7) {
                    val wd = DayOfWeek.of(d + 1)
                    Text(
                        wd.getDisplayName(java.time.format.TextStyle.NARROW, Locale.forLanguageTag("ru")),
                        style = MfText.labelMedium,
                        color = Color(palette.onSurfaceVariant),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            val first = month.atDay(1)
            val leading = (first.dayOfWeek.value - 1) // пустых ячеек до 1-го
            val cells = leading + month.lengthOfMonth()
            val rows = (cells + 6) / 7
            for (r in 0 until rows) {
                Row(Modifier.fillMaxWidth()) {
                    for (c in 0 until 7) {
                        val index = r * 7 + c - leading
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (index in 1..month.lengthOfMonth()) {
                                val date = month.atDay(index)
                                val key = date.toString()
                                val enabled = !date.isAfter(today)
                                val isSelected = key == selectedDay
                                val isToday = key == todayKey
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = MfSize.hitMin)
                                        .fillMaxWidth()
                                        .clickable(enabled = enabled) { onSelect(key) }
                                        .padding(MfSpace.s1),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size28()
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    isSelected -> Color(palette.primary)
                                                    else -> Color.Transparent
                                                },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            index.toString(),
                                            style = MfText.bodyMedium,
                                            color = when {
                                                !enabled -> Color(palette.onSurface).copy(alpha = 0.3f)
                                                isSelected -> Color(palette.onPrimary)
                                                else -> Color(palette.onSurface)
                                            },
                                        )
                                    }
                                    if (isToday && !isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .size28()
                                                .clip(CircleShape)
                                                .background(Color(palette.surfaceContainer)),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("Отмена", color = Color(palette.primary)) }
            }
        }
    }
}

// Мини-хелпер: ячейка дня — круг 28dp.
private fun Modifier.size28(): Modifier = this.then(Modifier.size(28.dp))
