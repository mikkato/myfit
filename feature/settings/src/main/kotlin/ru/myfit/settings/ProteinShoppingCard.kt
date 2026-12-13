package ru.myfit.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.nutrition.ProteinShoppingList
import ru.myfit.ui.FormSection
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfEmptyState
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/**
 * Карточка «Список добора белка» (ТЗ §6.3 VK-3, §12 M5): недельный дефицит
 * белка из дневника → пакет порций «добрать по N г» из топ-позиций поиска
 * ВкусВилла. Данные и сеть — за родителем (он же строит ссылку «Открыть в
 * ВкусВилле» и режет дефицит по history/TrendRepository): карточка чистая,
 * как AiBudgetScreen.
 *
 * Состояния: нет ВкусВилл-MCP (tools_cache пуст) → MfEmptyState с русской
 * подсказкой в Настройки; дефицит закрыт → честная «добор не нужен»; список
 * пуст (поиск не дал белковых позиций) → пустое состояние поиска.
 */
@Composable
fun ProteinShoppingCard(
    /** Недельный итог [ProteinShoppingList.weeklyDeficit] (null — данных нет). */
    weekDeficit: ProteinShoppingList.WeekDeficit?,
    /** Пакет порций [ProteinShoppingList.portionPlan] (пусто — пока нечего показать). */
    portions: List<ProteinShoppingList.Portion>,
    /** ВкусВилл-MCP подключён и tools_cache непуст (гейт graceful degradation R1). */
    vvAvailable: Boolean,
    /** Идёт загрузка позиций. */
    loading: Boolean,
    onOpenInVkusvill: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    FormSection(title = "Список добора белка", modifier = modifier) {
        if (!vvAvailable) {
            MfEmptyState(
                glyph = MfGlyph.apple,
                text = "Нужен ВкусВилл MCP в Настройках — включите сервер, чтобы собрать список.",
            )
            return@FormSection
        }
        when {
            weekDeficit == null -> Text(
                "Недельной истории дневника пока нет — список появится, когда будут записи за дни.",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )

            weekDeficit.closed -> Text(
                "Белковая норма недели набрана — добор не нужен.",
                style = MfText.bodyMedium,
            )

            else -> {
                Text(
                    "За неделю недобор белка ${weekDeficit.deficitG.toInt()} г — " +
                        "добрать по ${ProteinCardLogic.perDayGramsRu(weekDeficit.deficitG)} в день.",
                    style = MfText.bodyMedium,
                )
                if (loading) {
                    Text(
                        "Ищу белковые позиции ВкусВилла…",
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
                if (portions.isEmpty() && !loading) {
                    Text(
                        "Белковых позиций поиск пока не дал — попробуйте позже.",
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
                portions.forEach { portion ->
                    PortionRow(portion)
                }
                if (portions.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onOpenInVkusvill,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MfSize.hitMin),
                    ) {
                        Text("Открыть в ВкусВилле", style = MfText.labelLarge)
                    }
                }
            }
        }
    }
}

/** Одна позиция: название, граммовка и белок; справа цена (хит-строка rowListMin). */
@Composable
private fun PortionRow(portion: ProteinShoppingList.Portion) {
    val palette = LocalMfPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MfSize.rowListMin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Column(Modifier.weight(1f)) {
            Text(portion.name, style = MfText.bodyLarge)
            Text(
                "${portion.grams} г · белок ${BodyAssessLogic.fmt1(portion.proteinG)} г" +
                    (portion.kcal?.let { " · ${it.toInt()} ккал" } ?: ""),
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }
        portion.priceRub?.let {
            Text("${it} ₽", style = MfText.numberTable)
        }
    }
}
