package ru.myfit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign

/**
 * Волна «унификация интерфейса» (декабрь 2026): общие компоненты формы,
 * перенесённые из приватных копий `ProfileFormScreen` без изменения визуала —
 * эталон формы (стеклянные секции, чипы-вопросы, степперы) живёт теперь здесь.
 */

/**
 * Стеклянная секция формы (тот же стиль, что группы в «Настройках»):
 * заголовок + контент в одной карточке, вертикальный воздух между элементами.
 */
@Composable
fun FormSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .glassCard()
            .padding(MfSpace.s3),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Text(title, style = MfText.titleMedium)
        content()
    }
}

/** Вопрос анкеты внутри секции — крупнее подписей, мельче заголовков секций. */
@Composable
fun Question(text: String) {
    Text(text, style = MfText.titleSmall)
}

/**
 * Поток чипов одиночного выбора (перенос по ширине — Row с 5+ чипами
 * на узких экранах залезал за край). Повторный тап снимает выбор, если
 * [selected] совпал (для мультивыборных списков передавайте selected = null).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChipFlowRow(
    options: Iterable<T>,
    selected: T?,
    labelOf: (T) -> String,
    onPick: (T?) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = selected == option,
                onClick = { onPick(if (selected == option) null else option) },
                label = { Text(labelOf(option)) },
            )
        }
    }
}

/**
 * Степпер целого значения (хит кнопок 48dp по UI-DOC §1): «−», значение, «+».
 * value == null — «не отвечено»: первый «+» ставит min, первый «−» — max.
 */
@Composable
fun StepperRow(
    label: String,
    value: Int?,
    min: Int,
    max: Int,
    unit: String,
    onValue: (Int?) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Text(label, style = MfText.bodyMedium, modifier = Modifier.weight(1f))
        IconButton(
            onClick = { onValue(if (value == null) max else (value - 1).coerceAtLeast(min)) },
            modifier = Modifier.heightIn(min = MfSpace.s12).width(MfSpace.s12),
        ) { Text("−", style = MfText.titleMedium) }
        Text(
            text = if (value == null) "—" else if (unit.isEmpty()) "$value" else "$value $unit",
            style = MfText.bodyMedium,
        )
        IconButton(
            onClick = { onValue(if (value == null) min else (value + 1).coerceAtMost(max)) },
            modifier = Modifier.heightIn(min = MfSpace.s12).width(MfSpace.s12),
        ) { Text("+", style = MfText.titleMedium) }
    }
}

/**
 * Чип-переключатель (визуал chipVisual в хите chipHit 48 — доноры:
 * RangeChip «Веса», PresetChip периода отчёта, табы «Динамики»): pill,
 * selected — secondaryContainer, обычный — surfaceContainer.
 */
@Composable
fun MfPillChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = LocalMfPalette.current
    TextButton(
        onClick = onClick,
        enabled = enabled,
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
        )
    }
}
