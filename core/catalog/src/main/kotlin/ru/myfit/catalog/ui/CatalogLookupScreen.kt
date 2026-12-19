package ru.myfit.catalog.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import ru.myfit.model.MealType
import ru.myfit.model.Product
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfIcon
import androidx.compose.material3.IconButton
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/**
 * CatalogLookup-оверлей (ТЗ §5.1 п.1: onDecoded ведёт сюда; UI-док §2.4):
 * поле поиска + кнопка «Сканировать ещё» + выдача (ProductImage слева,
 * имя, ккал/100г). Каскад ищет вызывающий (app-wired callback [onSearch]):
 * экран-хост держит нормализацию и репозитории, экран — только состояние
 * ввода/выдачи. MISS (пустая выдача по коду) → [MissScreen] показывает хост
 * через [missCode].
 */
@Composable
fun CatalogLookupScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    results: List<Product>,
    missCode: String?,
    isOffline: Boolean,
    consecutiveMisses: Int,
    sessionAdded: Int,
    // Правка 19.12: название из name-only справочника по MISS-коду (плашка +
    // предзаполнение ручной формы). null — не найдено.
    nameHint: String? = null,
    nameHintSource: String? = null,
    onScanMore: () -> Unit,
    onSearch: () -> Unit,
    onPick: (Product) -> Unit,
    onManualCreate: () -> Unit,
    onFillLater: () -> Unit,
    // «Состав по названию» (владелец 15.12): вход в каскад ИИ→ресурсы→ручной;
    // null — хост не подключил функцию.
    onCompositionGuess: (() -> Unit)? = null,
    // Вход «Фото этикетки» (§5.4): null — кнопки нет (хост без vision-камеры);
    // нет-нулль — камера рядом со сканером штрихкода (хвост handoff M5 п.1).
    onLabelPhoto: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // Поиск по вводу (поправка владельца 17.12: «поиск не срабатывает, сразу
    // предлагает скан»): debounce 400 мс на локальный каскад (ТЗ §5.3 запрещает
    // search-as-you-type по СЕТИ OFF; локальный FTS дёшев и сети не трогает —
    // сеть ходит только по коду/скану). Пустой ввод даёт топ-10 недавних.
    LaunchedEffect(query) {
        kotlinx.coroutines.delay(400)
        onSearch()
    }
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = MfSpace.s4)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("Поиск продукта или код") },
                singleLine = true,
                modifier = Modifier.weight(1f).heightIn(min = MfSize.inputHit),
            )
            // Сканировать ещё — хит ≥48 dp (MfSize.iconBtnHit).
            IconButton(onClick = onScanMore, modifier = Modifier.heightIn(min = MfSize.hitMin)) {
                MfGlyph(glyph = MfGlyph.barcode, desc = "Сканировать ещё", size = MfIcon.bar)
            }
            // Фото этикетки (§5.4) — только когда хост дал вход.
            if (onLabelPhoto != null) {
                IconButton(
                    onClick = onLabelPhoto,
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) {
                    MfGlyph(glyph = MfGlyph.camera, desc = "Фото этикетки", size = MfIcon.bar)
                }
            }
        }
        Spacer(Modifier.height(MfSpace.s2))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onSearch) { Text("Искать") }
            // «Состав по названию» (владелец 15.12): если код не читается или
            // товара нет в справочнике — оценка состава моделью/поиск в ресурсах.
            if (onCompositionGuess != null) {
                TextButton(
                    onClick = onCompositionGuess,
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) { Text("Состав") }
            }
            if (sessionAdded > 0) {
                Text(
                    "Сессия: +$sessionAdded",
                    style = MfText.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    // Аудит-рой 17.12: без weight текст сплющивалось в столбик.
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
        if (missCode != null) {
            // Рой 19.12: weight(1f) — ветка получает остаток высоты оверлея,
            // иначе verticalScroll внутри MissScreen меряется бесконечностью
            // (scroll range = 0) и кнопки MISS уезжают за край.
            MissScreen(
                modifier = Modifier.weight(1f),
                code = missCode,
                consecutiveMisses = consecutiveMisses,
                isOffline = isOffline,
                nameHint = nameHint,
                nameHintSource = nameHintSource,
                onManual = onManualCreate,
                onFillLater = if (consecutiveMisses >= 3) onFillLater else null,
            )
        } else if (results.isEmpty()) {
            // Пустые состояния (аудит-рой 17.12): раньше MfEmptyState стоял ПОСЛЕ
            // LazyColumn в непрокручиваемом Column и отжимался за край — теперь
            // ветки взаимоисключающие и видны всегда.
            ru.myfit.ui.MfEmptyState(
                glyph = ru.myfit.ui.MfGlyph.barcode,
                text = when {
                    query.isNotBlank() && isOffline ->
                        "В офлайн-срезе не найдено — включите сеть"
                    query.isNotBlank() ->
                        "Ничего не найдено. Уточните название, отсканируйте код или создайте товар вручную."
                    else -> "Введите название продукта или отсканируйте код"
                },
            )
        } else {
            // Рой 19.12: weight(1f) — список берёт остаток высоты оверлея и
            // скроллится (без веса Column-хост мерял его бесконечностью:
            // видны были первые строки, хвост выдачи недостижим). Ключ строки
            // с индексом — дубли имён в recent не роняют LazyColumn.
            LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                itemsIndexed(results, key = { i, p -> "$i:${p.source}:${p.gtin ?: p.name}" }) { _, p ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MfSize.rowEntryMin)
                            .clickable { onPick(p) }
                            .padding(vertical = MfSpace.s2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProductImage(gtin = p.gtin, name = p.name, size = MfSize.avatarSize)
                        Spacer(Modifier.width(MfSpace.s3))
                        Column(Modifier.weight(1f)) {
                            Text(
                                p.name,
                                style = MfText.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${p.nutriments.kcal100g.toInt()} ккал/100 г",
                                style = MfText.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                // Рой 19.12: при крупном шрифте строка не должна
                                // переноситься и раздувать row.
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}