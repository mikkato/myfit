package ru.myfit.charts.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ru.myfit.charts.ChartLegendIcons
import ru.myfit.charts.LegendEntry
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfIcon
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/**
 * Легенда графика таблицей с пиктограммами (правка владельца 13.12): строка =
 * глиф серии (тонирован её цветом) + подпись; тонкие разделители — «таблица».
 * Рисуется ВНУТРИ стеклянной карточки графика — собственной подложки не имеет
 * (double-card запрещён доктриной).
 */
@Composable
fun MfLegendTable(
    entries: List<LegendEntry>,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) return
    val roles = LocalMfPalette.current
    val palette = ChartPalette.remember()
    Column(modifier = modifier.fillMaxWidth()) {
        entries.forEachIndexed { index, entry ->
            if (index > 0) {
                HorizontalDivider(
                    color = Color(roles.outlineVariant).copy(alpha = 0.4f),
                    thickness = 1.dp,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = MfSpace.s2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
            ) {
                MfGlyph(
                    glyph = glyphRes(ChartLegendIcons.glyphName(entry.label)),
                    desc = "",
                    size = MfIcon.inline,
                    tint = palette.color(entry.style),
                )
                Text(
                    entry.label,
                    style = MfText.bodySmall,
                    color = Color(roles.onSurface),
                )
            }
        }
    }
}

/** Имя глифа реестра (чистая логика ChartLegendIcons) -> ресурс MfGlyph. */
private fun glyphRes(name: String): Int = when (name) {
    "target" -> MfGlyph.target
    "battery" -> MfGlyph.battery
    "linechart" -> MfGlyph.linechart
    "flame" -> MfGlyph.flame
    "steak" -> MfGlyph.steak
    "avocado" -> MfGlyph.avocado
    "bread" -> MfGlyph.bread
    "moon" -> MfGlyph.moon
    "sparkles" -> MfGlyph.sparkles
    "meditate" -> MfGlyph.meditate
    "timer" -> MfGlyph.timer
    "stopwatch" -> MfGlyph.stopwatch
    "steps" -> MfGlyph.steps
    "heart" -> MfGlyph.heart
    "heartEcg" -> MfGlyph.heartEcg
    "scale" -> MfGlyph.scale
    "drop" -> MfGlyph.drop
    else -> MfGlyph.linechart
}
