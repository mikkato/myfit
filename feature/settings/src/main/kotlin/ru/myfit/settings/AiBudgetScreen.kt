package ru.myfit.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfPillChip
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate
import ru.myfit.ui.FormSection

/**
 * Экран «Бюджет ИИ» (research token-budget, ux-вердикт §3.1/§3.4): карточка
 * живёт оверлеем из Настроек — поле месячного лимита, пресеты-чипы, рекомендуемый
 * минимум (не блокируется — предупреждение), прогресс расхода месяца с разбивкой
 * по origin и лестница статусной строки (OK/80/95/100).
 *
 * Тексты — канон реестра ux §3.4 (числовые подстановки — параметры). Экран
 * получает только данные ([usedTokens]/[byOriginLabels] готовит :app):
 * feature:settings не зависит от :core:inference. Прогноз «хватит до» и
 * «остаток запросов» при отсутствии истории СКРЫВАЮТСЯ (вердикт §1: никогда
 * не выдумываются) — здесь их нет вовсе в v1.
 */
@Composable
fun AiBudgetScreen(
    budgetTokens: Long,
    usedTokens: Long,
    byOriginLabels: List<Pair<String, Long>>,
    minRecommendation: Int,
    /** Русская подпись месяца расхода («декабрь»). */
    monthLabelRu: String,
    /** Русская подпись даты сброса («1 января»). */
    resetLabelRu: String,
    onSaveBudget: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    var input by remember(budgetTokens) {
        mutableStateOf(if (budgetTokens > 0L) budgetTokens.toString() else "")
    }
    var showError by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        // ── Лимит ────────────────────────────────────────────────────────────
        FormSection(title = "Лимит") {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.filter(Char::isDigit).take(12) },
                label = { Text("Лимит токенов на месяц") },
                placeholder = { Text("мин. ${formatIntRu(minRecommendation)}") },
                singleLine = true,
                isError = showError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                textStyle = MfText.numberTable,
                modifier = Modifier.fillMaxWidth(),
            )
            if (showError) {
                Text(
                    "Укажите число токенов",
                    style = MfText.bodySmall,
                    color = Color(palette.kcalOver),
                )
            }
            Text(
                "Рекомендуемый минимум — ${formatIntRu(minRecommendation)} токенов. " +
                    "При меньшем лимите расхода может не хватить на полный месяц.",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
            val parsed = input.trim().toLongOrNull()
            if (parsed != null && parsed > 0L && parsed < minRecommendation) {
                MfWarnPlate(
                    "Лимит ниже рекомендуемого — до конца месяца расхода может не хватить",
                    kind = MfPlateKind.WARN,
                )
            }
            BudgetPresetRow(
                budgetTokens = budgetTokens,
                onPick = { value ->
                    onSaveBudget(value)
                    input = if (value > 0L) value.toString() else ""
                    showError = false
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MfSpace.s2, Alignment.End),
            ) {
                TextButton(
                    onClick = {
                        val value = input.trim().toLongOrNull()
                        if (input.isNotBlank() && value == null) {
                            showError = true
                        } else {
                            showError = false
                            onSaveBudget(value ?: 0L)
                        }
                    },
                    modifier = Modifier.height(MfSize.hitMin),
                ) { Text("Сохранить") }
            }
            if (budgetTokens <= 0L) {
                Text(
                    "Лимит отключён. Расход не ограничен — следите за балансом эндпоинта сами.",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
        }

        // ── Расход этого месяца ──────────────────────────────────────────────
        FormSection(title = "Расход этого месяца") {
            if (budgetTokens > 0L) {
                Text(
                    "Израсходовано за $monthLabelRu",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "${formatIntRu(usedTokens)} из ${formatIntRu(budgetTokens)}",
                        style = MfText.numberTable,
                    )
                    Text(
                        "${percentOf(usedTokens, budgetTokens)} %",
                        style = MfText.numberSmall,
                        color = Color(budgetBarColor(palette.kcalGood, palette.kcalWarning, palette.kcalOver, usedTokens, budgetTokens)),
                    )
                }
                BudgetProgressBar(usedTokens, budgetTokens)
            } else {
                Text(
                    "Лимит не задан — расход считается справочно.",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
            // Разбивка по origin (Claude Code «What's contributing» — упрощённо).
            byOriginLabels.filter { it.second > 0L }.forEach { (label, tokens) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        label,
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                    Text(formatIntRu(tokens), style = MfText.numberSmall)
                }
            }
            // Лестница статусной строки (ux FROZEN 2/3): BLOCK — ERROR-плашка
            // с датой сброса; 95 — анонс экономного режима; иначе — тишина.
            val percent = if (budgetTokens > 0L) percentOf(usedTokens, budgetTokens) else 0
            when {
                budgetTokens > 0L && usedTokens >= budgetTokens -> MfWarnPlate(
                    "Месячный бюджет ИИ исчерпан. Расход ${formatIntRu(usedTokens)} токенов " +
                        "достиг лимита. Ассистент не отвечает до $resetLabelRu.",
                    kind = MfPlateKind.ERROR,
                )
                budgetTokens > 0L && percent >= 95 -> MfWarnPlate(
                    "Режим экономии: ответы короче, история укорочена. " +
                        "Включится обратно после сброса $resetLabelRu.",
                    kind = MfPlateKind.WARN,
                )
                budgetTokens > 0L && usedTokens == 0L -> Text(
                    "Бюджет не используется",
                    style = MfText.bodySmall,
                    color = Color(palette.onSurfaceVariant),
                )
            }
            // Честность оценки (ux §2.1 OpenAI / §3.4 «Сброс»).
            Text(
                "Сброс — $resetLabelRu. Счётчик учитывает реальные токены ответа; " +
                    "если эндпоинт их не возвращает, объём оценивается и может " +
                    "отличаться на несколько запросов.",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }
    }
}

/** Пресеты-чипы (ux §3.1/industry §5): 150k / 500k / 1M / «Выключен» (0). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BudgetPresetRow(
    budgetTokens: Long,
    onPick: (Long) -> Unit,
) {
    val presets = listOf(
        150_000L to formatIntRu(150_000),
        500_000L to formatIntRu(500_000),
        1_000_000L to formatIntRu(1_000_000),
        0L to "Выключен",
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
        presets.forEach { (value, label) ->
            MfPillChip(
                label = label,
                selected = budgetTokens == value,
                onClick = { onPick(value) },
            )
        }
    }
}

/**
 * Линейный бар расхода — паттерн MacroBar из Дневника (трек 6dp,
 * surfaceContainer), цвета пороги Ккал-кольца (UI-DOC §2.1: ≤80 % good,
 * 80–100 % warning, >100 % over — визуальный язык уже выучен).
 */
@Composable
private fun BudgetProgressBar(used: Long, budget: Long) {
    val palette = LocalMfPalette.current
    val fraction = if (budget > 0L) {
        (used.toFloat() / budget.toFloat()).coerceIn(0f, 1f)
    } else 0f
    Spacer(Modifier.height(MfSpace.s1))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Color(palette.surfaceContainer)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(
                    Color(
                        budgetBarColor(
                            palette.kcalGood, palette.kcalWarning, palette.kcalOver,
                            used, budget,
                        ),
                    ),
                ),
        )
    }
}

/** Цвет по порогам Ккал-кольца (UI-DOC §2.1). */
private fun budgetBarColor(good: Int, warning: Int, over: Int, used: Long, budget: Long): Int {
    if (budget <= 0L) return good
    val percent = percentOf(used, budget)
    return when {
        percent > 100 -> over
        percent >= 80 -> warning
        else -> good
    }
}

/** Целое число процентов (округление вниз, как в кольце). */
private fun percentOf(used: Long, budget: Long): Int =
    if (budget <= 0L) 0 else ((used * 100L) / budget).toInt()

/** Пробелы-разделители тысяч («500 000») — ru-группировка неразрывным пробелом. */
private fun formatIntRu(value: Long): String {
    val digits = kotlin.math.abs(value).toString()
    return buildString {
        if (value < 0) append('-')
        digits.forEachIndexed { i, c ->
            if (i > 0 && (digits.length - i) % 3 == 0) append(' ')
            append(c)
        }
    }
}

private fun formatIntRu(value: Int): String = formatIntRu(value.toLong())
