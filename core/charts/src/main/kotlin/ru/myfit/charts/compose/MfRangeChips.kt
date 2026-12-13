package ru.myfit.charts.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import androidx.compose.foundation.layout.padding
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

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
            RangePillChip(label = days.toString(), selected = days == selectedDays) { onSelect(days) }
        }
    }
}

/** Чип-переключатель (хит chipHit 48, визуал chipVisual 32, pill). */
@Composable
private fun RangePillChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalMfPalette.current
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = MfSize.chipHit)
            .background(
                Color(if (selected) palette.secondaryContainer else palette.surfaceContainer),
                MfRadius.pill,
            ),
    ) {
        Text(
            label,
            style = MfText.labelLarge,
            color = Color(if (selected) palette.onSecondaryContainer else palette.onSurfaceVariant),
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = MfSize.chipVisual).padding(horizontal = MfSpace.s2),
        )
    }
}
