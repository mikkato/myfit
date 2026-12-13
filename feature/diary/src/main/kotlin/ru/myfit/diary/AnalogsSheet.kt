package ru.myfit.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.glassCard

/**
 * Кандидат-аналог для sheet'а (ТЗ §6.3 VK-2, M3). Родитель маппит
 * `ru.myfit.catalog.vv.VvProduct` сюда — feature/diary не зависит от
 * :core:catalog (UI-минимум polymer, проводку пишет родитель). КБЖУ на 100 г;
 * null — данных нет, метка не показывается.
 */
data class AnalogItem(
    val id: Int,
    val name: String,
    val kcal100g: Double?,
    val protein100g: Double?,
    val priceRub: Int? = null,
)

/** Относительная метка аналога к текущему товару («больше белка/меньше ккал»). */
enum class AnalogDelta {
    BetterProtein,
    FewerKcal,
    Neutral,
}

/**
 * Чистая diff-функция метки (хост-тест AnalogsDeltaTest): «больше белка» —
 * строго больше по белку и ккал не больше; «меньше ккал» — строго меньше по
 * ккал и белок не меньше. Без любых из четырёх чисел — Neutral (не выдумываем).
 */
fun analogDelta(
    currentKcal: Double?,
    currentProtein: Double?,
    candidateKcal: Double?,
    candidateProtein: Double?,
): AnalogDelta {
    if (currentKcal == null || currentProtein == null ||
        candidateKcal == null || candidateProtein == null
    ) {
        return AnalogDelta.Neutral
    }
    return when {
        candidateProtein > currentProtein && candidateKcal <= currentKcal ->
            AnalogDelta.BetterProtein
        candidateKcal < currentKcal && candidateProtein >= currentProtein ->
            AnalogDelta.FewerKcal
        else -> AnalogDelta.Neutral
    }
}

/** Текст метки (только русские строки, без эмодзи). */
fun AnalogDelta.labelRu(): String = when (this) {
    AnalogDelta.BetterProtein -> "больше белка"
    AnalogDelta.FewerKcal -> "меньше ккал"
    AnalogDelta.Neutral -> ""
}

/**
 * Sheet «Аналог по КБЖУ» (ТЗ §6.3 VK-2): список аналогов относительно текущего
 * товара; тап по строке — [onPick] (открытие карточки/добавление решает
 * родитель). Кнопка-инициатор «Аналог по КБЖУ» и загрузка [candidates] через
 * VvCatalog.analogs — проводка родителя («родителю в проводку»).
 */
@Composable
fun AnalogsSheet(
    currentName: String,
    currentKcal: Double?,
    currentProtein: Double?,
    candidates: List<AnalogItem>,
    onPick: (AnalogItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MfSpace.s4, vertical = MfSpace.s3),
    ) {
        Text("Аналог по КБЖУ", style = MfText.titleMedium)
        Spacer(Modifier.height(MfSpace.s1))
        Text(
            "К текущему: $currentName",
            style = MfText.bodySmall,
            color = Color(palette.onSurfaceVariant),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(MfSpace.s3))
        if (candidates.isEmpty()) {
            Text(
                "Аналогов не нашлось",
                style = MfText.bodyMedium,
                color = Color(palette.onSurfaceVariant),
            )
            return@Column
        }
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            items(candidates, key = { it.id }) { candidate ->
                AnalogRow(
                    currentKcal = currentKcal,
                    currentProtein = currentProtein,
                    candidate = candidate,
                    onClick = { onPick(candidate) },
                )
                HorizontalDivider(color = Color(palette.outlineVariant))
            }
        }
    }
}

@Composable
private fun AnalogRow(
    currentKcal: Double?,
    currentProtein: Double?,
    candidate: AnalogItem,
    onClick: () -> Unit,
) {
    val palette = LocalMfPalette.current
    val delta = analogDelta(currentKcal, currentProtein, candidate.kcal100g, candidate.protein100g)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MfSize.rowListMin)
            .padding(vertical = MfSpace.s1)
            .glassCard()
            .clickable(onClick = onClick)
            .padding(horizontal = MfSpace.s3, vertical = MfSpace.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LetterStub(name = candidate.name, size = MfSize.avatarSize)
        Spacer(Modifier.width(MfSpace.s3))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                candidate.name,
                style = MfText.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
                Text(
                    macroLine(candidate),
                    style = MfText.numberSmall,
                    color = Color(palette.onSurfaceVariant),
                )
                if (delta != AnalogDelta.Neutral) {
                    Text(
                        delta.labelRu(),
                        style = MfText.labelMedium,
                        color = Color(palette.primary),
                    )
                }
            }
        }
        if (candidate.priceRub != null) {
            Spacer(Modifier.width(MfSpace.s2))
            Text("${candidate.priceRub} ₽", style = MfText.numberTable)
        }
    }
}

/** «117 ккал · Б 17»; прочерк при отсутствии чисел (метрика решения — ккал/белок). */
private fun macroLine(item: AnalogItem): String {
    val kcal = item.kcal100g?.let { "${it.toInt()} ккал" } ?: "— ккал"
    val protein = item.protein100g?.let { "Б ${it.toInt()}" } ?: "Б —"
    return "$kcal · $protein"
}

/**
 * Заглушка картинки в стиле ProductImage-буквы (локально, без импорта
 * catalog-ui — чужая территория): плитка с первой буквой названия.
 */
@Composable
fun LetterStub(name: String, modifier: Modifier = Modifier, size: Dp = MfSize.avatarSize) {
    val palette = LocalMfPalette.current
    val letter = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "—"
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(MfRadius.sm))
            .background(Color(palette.surfaceContainer)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            letter,
            style = MfText.titleMedium,
            color = Color(palette.onSurfaceVariant),
        )
    }
}
