package ru.myfit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.aichat.ChatMarkdownLite
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfIcon
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate

/**
 * Системный промпт ИИ-разбора рациона (поправки владельца 17.12): структура
 * ответа фиксирована, числа вне данных запрещены.
 */
object RationAnalysisPrompt {
    val systemRu = "Ты — внимательный нутрициолог. Дай структурированный разбор " +
        "рациона по-русски: ВВОД, ЧТО ХОРОШО, ЧЕГО НЕ ХВАТАЕТ/ИЗБЫТОК, ВЫВОДЫ, " +
        "РЕКОМЕНДАЦИИ (маркированные списки -). Не выдумывай числа, которых нет " +
        "в данных."
}

/** Снимок состояния оверлея «ИИ-анализ рациона» (данные собирает :app). */
data class RationAnalysisState(
    /** Кэш последнего ответа модели — повторное открытие не перезапускает ИИ. */
    val answer: String? = null,
    /** Генерация идёт. */
    val running: Boolean = false,
    /** Нет включённого эндпоинта/движка — плашка, результат не выдумываем. */
    val aiUnavailable: Boolean = false,
    /** Ошибка запроса/разбора — русская строка-плашка. */
    val error: String? = null,
    /** Есть ли что анализировать (записи дня). */
    val hasEntries: Boolean = false,
)

/**
 * Оверлей «ИИ-анализ рациона» (поправки владельца 17.12): кнопка
 * «Проанализировать» → структурированный разбор рациона от модели (поток
 * токенов, рендер ChatMarkdownLite). Запуск — ТОЛЬКО по кнопке; кэш
 * последнего результата живёт в state вызывающего, повторный тап
 * перегенерирует. Ошибки и отсутствие эндпоинта — MfWarnPlate (не врать
 * про результат).
 */
@Composable
fun RationAnalysisOverlay(
    state: RationAnalysisState,
    onRun: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = MfSpace.s2),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        if (state.aiUnavailable) {
            MfWarnPlate(
                "ИИ недоступен — настройте LLM-эндпоинт в Настройках",
                kind = MfPlateKind.WARN,
            )
        }
        if (state.error != null) {
            MfWarnPlate(state.error, kind = MfPlateKind.ERROR)
        }
        if (!state.hasEntries && !state.running && state.answer == null) {
            // Аудит-рой 17.12: hero-глиф + центр, как в RationOverlay (§1.8).
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = MfSpace.s8),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MfGlyph(
                    glyph = MfGlyph.sparkles,
                    desc = "Пусто",
                    size = MfIcon.heroEmpty,
                    tint = Color(palette.onSurfaceVariant),
                )
                Spacer(Modifier.height(MfSpace.s3))
                Text(
                    "Записей за день пока нет — сначала добавьте блюда в дневник.",
                    style = MfText.bodyMedium,
                    color = Color(palette.onSurfaceVariant),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        // Кнопка запуска (хит ≥ btnHit): глиф sparkles + подпись.
        TextButton(
            onClick = onRun,
            enabled = !state.running && state.hasEntries && !state.aiUnavailable,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.btnHit),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
            ) {
                MfGlyph(
                    glyph = MfGlyph.sparkles,
                    desc = "ИИ-анализ",
                    size = MfIcon.inline,
                    tint = Color(palette.primary),
                )
                Text(
                    when {
                        state.running -> "Анализирую…"
                        state.answer != null -> "Проанализировать заново"
                        else -> "Проанализировать"
                    },
                    style = MfText.labelLarge,
                )
            }
        }
        // Живой поток: текст появляется по мере токенов; пустой ответ
        // до запуска не рисуем («…» — только во время генерации).
        val text = state.answer ?: if (state.running) "…" else null
        if (text != null) {
            Text(
                ChatMarkdownLite.render(text),
                style = MfText.bodyMedium,
                color = Color(palette.onSurface),
            )
        }
        Spacer(Modifier.height(MfSpace.s4))
    }
}
