package ru.myfit.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.ui.FormSection
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfConfirm
import ru.myfit.ui.MfEmptyState
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfIcon
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate

/**
 * Экран «LLM-эндпоинты» (ТЗ §9.1.5: CRUD + probe): список сохранённых
 * эндпоинтов с кратким статусом последней проверки, кнопка «Добавить
 * эндпоинт», правка/удаление/тумблер включения. Данные поставляет :app
 * (LlmEndpointRepository через AppContainer) — экран чистый, только
 * строки-модели и колбэки (паттерн AiBudgetScreen).
 *
 * Probe живёт в [EndpointSetupScreen]; здесь — вход в форму и быстрый
 * «Перепроверить» для уже проверенного эндпоинта (тот же оверлей формы с
 * автостартом пробы решает :app, экрану хватает [onReprobe]).
 */

/** Строка списка (зеркало LlmEndpoint из :core:inference, без секретов). */
data class LlmEndpointRowUi(
    val id: String,
    val baseUrl: String,
    val model: String,
    val contextWindow: Int,
    val enabled: Boolean,
    /** Маска ключа из репозитория («не задан», если нет). */
    val apiKeyMasked: String,
    /** 0 — probe ещё не выполнялась. */
    val lastProbeAt: Long = 0L,
    /** Подтверждён ли tool-calling последней пробой (capabilities_json). */
    val toolCalling: Boolean = false,
    /** Русская строка статуса последней проверки (ГОТОВАЯ, :app форматирует). */
    val probeStatus: String? = null,
)

/**
 * Русская строка статуса строки списка: модель + контекст + подпись probe.
 * [:app] может передать свою [LlmEndpointRowUi.probeStatus] — тогда она
 * используется как есть; здесь канон для случая «probeStatus не задана».
 */
fun endpointProbeStatusLabel(row: LlmEndpointRowUi): String {
    row.probeStatus?.let { return it }
    return when {
        row.lastProbeAt == 0L -> "Ещё не проверен"
        !row.toolCalling -> "Проверен — ассистент будет работать без инструментов"
        else -> "Проверен"
    }
}

/** Модель отображается «—» когда пустая (канон пустых значений myfit). */
fun endpointModelLabel(model: String): String = model.ifBlank { "—" }

@Composable
fun LlmEndpointsScreen(
    endpoints: List<LlmEndpointRowUi>,
    /** Тап «Добавить эндпоинт» — :app открывает оверлей EndpointSetupScreen (isNew). */
    onAdd: () -> Unit,
    /** Тап по строке — правка (тот же оверлей, isNew = false). */
    onEdit: (String) -> Unit,
    /** Быстрая перепроверка без входа в форму. */
    onReprobe: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    /** Подтверждение удаления уже показал экран (MfConfirm), id согласован. */
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    var pendingDelete by remember { mutableStateOf<LlmEndpointRowUi?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            // Запас под навбар поверх оверлея (аудит 13.12).
            .padding(bottom = MfSize.scrollBottomFab),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        if (endpoints.isEmpty()) {
            MfEmptyState(
                glyph = MfGlyph.chip,
                text = "Эндпоинтов пока нет. Добавьте адрес OpenAI-совместимого " +
                    "сервера — ассистент заработает на вашей модели.",
            )
        } else {
            FormSection(title = "Эндпоинты") {
                endpoints.forEach { row ->
                    EndpointRow(
                        row = row,
                        onEdit = { onEdit(row.id) },
                        onReprobe = { onReprobe(row.id) },
                        onToggle = { want -> onToggle(row.id, want) },
                        onDelete = { pendingDelete = row },
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s2, Alignment.End),
        ) {
            TextButton(
                onClick = onAdd,
                modifier = Modifier.height(MfSize.hitMin),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MfGlyph(
                        glyph = MfGlyph.plus,
                        desc = "",
                        size = MfIcon.inline,
                        tint = Color(palette.onSurfaceVariant),
                    )
                    Spacer(Modifier.width(MfSpace.s1))
                    Text("Добавить эндпоинт")
                }
            }
        }
        // Аудит 14.12 (волна 2): голая подпись о ключах → плашка WARN
        // (в оверлее glassCard-подложки нет — плашка остаётся различимой).
        MfWarnPlate(
            "Ключи хранятся на устройстве в зашифрованном виде и не " +
                "покидают его кроме запросов к адресу эндпоинта.",
        )
    }

    pendingDelete?.let { victim ->
        MfConfirm(
            title = "Удалить эндпоинт?",
            message = "Адрес «" + victim.baseUrl + "» и его сохранённый ключ " +
                "будут удалены с устройства.",
            confirmLabel = "Удалить",
            onConfirm = {
                onDelete(victim.id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

/**
 * Строка эндпоинта: адрес, модель/контекст, статус probe, тумблер, «Перепроверить»,
 * «Удалить». Тап по верхней части — правка. Все хиты ≥ MfSize.hitMin.
 */
@Composable
private fun EndpointRow(
    row: LlmEndpointRowUi,
    onEdit: () -> Unit,
    onReprobe: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(palette.surfaceContainer), MfRadius.shapeSm)
            .padding(MfSpace.s2),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = onEdit,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MfSize.hitMin),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Text(row.baseUrl, style = MfText.bodyMedium)
                    Text(
                        endpointModelLabel(row.model) + " · контекст " + row.contextWindow,
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                    Text(
                        endpointProbeStatusLabel(row),
                        style = MfText.bodySmall,
                        color = Color(
                            if (row.lastProbeAt == 0L) {
                                palette.onSurfaceVariant
                            } else {
                                palette.kcalGood
                            },
                        ),
                    )
                }
            }
            Switch(checked = row.enabled, onCheckedChange = onToggle)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s2, Alignment.End),
        ) {
            TextButton(
                onClick = onReprobe,
                enabled = row.baseUrl.isNotBlank(),
                modifier = Modifier.height(MfSize.hitMin),
            ) { Text("Перепроверить") }
            TextButton(
                onClick = onDelete,
                modifier = Modifier.height(MfSize.hitMin),
            ) {
                Text("Удалить", color = Color(palette.kcalOver))
            }
        }
    }
}
