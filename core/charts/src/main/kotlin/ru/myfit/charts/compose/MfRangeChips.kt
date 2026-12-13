package ru.myfit.charts.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ru.myfit.ui.MfPillChip
import ru.myfit.ui.MfSpace

/**
 * Унифицированный диапазон графика (CHARTS-DESIGN C-6): 7 | 30 | 90 | 365,
 * значение общее для экрана, хранит вызывающий (SettingsKv, §10.2).
 */
object MfRange {
    val DAYS = listOf(7, 30, 90, 365)
    val DEFAULT = 30
}

/**
 * Чипы диапазона 7 | 30 | 90 | 365 (обобщённый RangeChip из
 * WeightScreen:123-141): визуал chipVisual 32 в хите chipHit 48, pill,
 * selected — secondaryContainer. Подписи — числа дней (русских слов нет).
 * Визуал целиком — общий MfPillChip (унификация 13.12): приватный
 * RangePillChip дублировал его разметку (аудит-хвост M5 п.4).
 */
@Composable
fun MfRangeChips(
    selectedDays: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.semantics { contentDescription = "Диапазон графика" },
        horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MfRange.DAYS.forEach { days ->
            MfPillChip(
                label = days.toString(),
                selected = days == selectedDays,
                onClick = { onSelect(days) },
            )
        }
    }
}
