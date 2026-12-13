package ru.myfit.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfEmptyState
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfPillChip
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/**
 * Источник журнала для экрана «Логи» — без зависимости от Android и от
 * :core:log: :app реализует его поверх MfDebugLog (readAll/clear).
 */
interface LogSource {
    /** Весь журнал старым → новым ('' когда пусто). */
    fun readAll(): String

    /** Полный сброс журнала. */
    fun clear()

    /** Суммарный размер на диске, байт (справочно; 0 — неизвестно). */
    fun sizeBytes(): Long = 0L
}

/** Уровень-фильтр ленты (чипы V/D/I/W/E). */
private val LogLevelChips = listOf('V', 'D', 'I', 'W', 'E')

/**
 * Экран «Логи» (отладка, debug-only — открывается из Настроек родителем):
 * лента записей моноширинно и мелко, автоскролл вниз при новых строках,
 * чипы-фильтры уровней, поиск подстрокой, счётчик «N строк · размер»,
 * кнопки «Копировать»/«Экспорт»/«Очистить» — буфер обмена и шаринг строит
 * :app через колбэки, экран отдаёт только текст ленты.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogScreen(
    source: LogSource,
    onCopyAll: (String) -> Unit,
    onExport: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    var rawText by remember { mutableStateOf(source.readAll()) }
    var sizeBytes by remember { mutableStateOf(source.sizeBytes()) }
    var query by remember { mutableStateOf("") }
    var levels by remember { mutableStateOf(emptySet<Char>()) }
    var autoScroll by remember { mutableStateOf(true) }

    val entries = remember(rawText) { LogFeed.parse(rawText) }
    val visible = remember(entries, levels, query) {
        LogFeed.filter(entries, levels, query)
    }
    val feedText = remember(visible) { LogFeed.render(visible) }

    fun reload() {
        rawText = source.readAll()
        sizeBytes = source.sizeBytes()
    }

    val listState = rememberLazyListState()
    LaunchedEffect(visible.size, rawText) {
        if (autoScroll && visible.isNotEmpty()) {
            listState.animateScrollToItem(visible.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(bottom = MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        // ── Фильтры ──────────────────────────────────────────────────────────
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
            LogLevelChips.forEach { level ->
                MfPillChip(
                    label = level.toString(),
                    selected = level in levels,
                    onClick = {
                        levels = if (level in levels) levels - level else levels + level
                    },
                )
            }
            MfPillChip(
                label = "Вниз",
                selected = autoScroll,
                onClick = { autoScroll = !autoScroll },
            )
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Поиск по журналу") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            modifier = Modifier.fillMaxWidth(),
        )

        // ── Счётчик ──────────────────────────────────────────────────────────
        val sizePart = if (sizeBytes > 0L) " · ${LogFeed.formatRuBytes(sizeBytes)}" else ""
        Text(
            "${LogFeed.formatRuLines(visible.size)}$sizePart",
            style = MfText.bodySmall,
            color = Color(palette.onSurfaceVariant),
        )

        // ── Лента ────────────────────────────────────────────────────────────
        if (entries.isEmpty()) {
            MfEmptyState(
                glyph = MfGlyph.gear,
                text = "Журнал пуст — отладочная запись включена только в debug-сборке.",
                modifier = Modifier.fillMaxWidth().padding(top = MfSpace.s6),
            )
        } else if (visible.isEmpty()) {
            MfEmptyState(
                glyph = MfGlyph.gear,
                text = "Ничего не найдено — ослабьте фильтр или поиск.",
                modifier = Modifier.fillMaxWidth().padding(top = MfSpace.s6),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(
                        Color(palette.surfaceContainer),
                        MfRadius.shapeMd,
                    )
                    .padding(MfSpace.s2),
                verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
            ) {
                items(visible, key = null) { entry ->
                    LogEntryLine(entry)
                }
            }
        }

        // ── Действия ─────────────────────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s2, Alignment.End),
        ) {
            OutlinedButton(
                onClick = { onCopyAll(feedText) },
                enabled = feedText.isNotEmpty(),
                modifier = Modifier.heightIn(min = MfSize.hitMin),
            ) { Text("Копировать") }
            OutlinedButton(
                onClick = { onExport(feedText) },
                enabled = feedText.isNotEmpty(),
                modifier = Modifier.heightIn(min = MfSize.hitMin),
            ) { Text("Экспорт") }
            OutlinedButton(
                onClick = {
                    source.clear()
                    onClear()
                    reload()
                },
                modifier = Modifier.heightIn(min = MfSize.hitMin),
            ) { Text("Очистить") }
        }
        // Обновление по запросу (лента читается при открытии; кнопка — редкая).
        OutlinedButton(
            onClick = ::reload,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.hitMin),
        ) { Text("Обновить") }
        Spacer(Modifier.height(MfSpace.s1))
    }
}

/** Одна запись ленты: моноширинно, 11sp, цвет заголовка по уровню. */
@Composable
private fun LogEntryLine(entry: LogEntry) {
    val palette = LocalMfPalette.current
    val headerColor = when (entry.level) {
        'E' -> Color(palette.bannerErrText)
        'W' -> Color(palette.bannerWarnText)
        else -> Color(palette.onSurface)
    }
    Column {
        entry.lines.forEachIndexed { index, line ->
            Text(
                line,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = if (index == 0) headerColor else Color(palette.onSurfaceVariant),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
