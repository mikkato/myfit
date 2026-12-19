package ru.myfit.charts.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
 *
 * Правка владельца 19.12 («привязывай к легенде, сделай опцию выключения
 * элементов»): строки с [LegendEntry.seriesId] кликабельны — выключают/включают
 * свою серию (и горизонталь цели для id "goal") через [onToggle]; скрытая
 * строка приглушена, справа — глиф-маркер состояния.
 */
@Composable
fun MfLegendTable(
    entries: List<LegendEntry>,
    modifier: Modifier = Modifier,
    hiddenIds: Set<String> = emptySet(),
    onToggle: ((String) -> Unit)? = null,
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
            val toggleable = onToggle != null && entry.seriesId.isNotEmpty()
            val hidden = entry.seriesId in hiddenIds
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (toggleable) 40.dp else 0.dp)
                    .padding(vertical = MfSpace.s2)
                    .then(if (toggleable) Modifier.clickable { onToggle(entry.seriesId) } else Modifier),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
            ) {
                MfGlyph(
                    glyph = glyphRes(ChartLegendIcons.glyphName(entry.label)),
                    desc = "",
                    size = MfIcon.inline,
                    tint = palette.color(entry.style),
                    modifier = Modifier.alpha(if (hidden) 0.35f else 1f),
                )
                Text(
                    entry.label,
                    style = MfText.bodySmall,
                    color = Color(roles.onSurface),
                    modifier = Modifier.alpha(if (hidden) 0.45f else 1f),
                )
                Spacer(Modifier.weight(1f))
                if (toggleable) {
                    // Material3 Switch — прецедент ReminderLine (SettingsScreen:459).
                    Switch(
                        checked = !hidden,
                        onCheckedChange = { onToggle(entry.seriesId) },
                    )
                }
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
