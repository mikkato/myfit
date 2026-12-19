package ru.myfit.catalog.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import ru.myfit.model.MealType
import ru.myfit.model.Nutriments
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText

/**
 * Карточка товара + граммовка (ТЗ §5.3 «экран граммовки», UI-док §2.4/§2.12):
 * слайдер 0–500, чипы ±10/25/50/100, «Порция ×N» при portion_g, предпросмотр
 * ккал/Б/Ж/У, «Добавить в <приём>» (приём угадан по времени на call site),
 * «Сканировать ещё» + счётчик сессии «Сессия: +N» (ТЗ §5.3).
 */
@Composable
fun ProductCardSheet(
    name: String,
    brand: String?,
    nutriments: Nutriments,
    grams: Int,
    onGramsChange: (Int) -> Unit,
    meal: MealType,
    sessionAdded: Int,
    onAdd: (grams: Int) -> Unit,
    onScanMore: () -> Unit,
    // Встроенный каталог (поправки владельца 17.12): ГИ, противопоказания,
    // аллергены — показываются когда слой каталога их знает.
    gi: Int? = null,
    contraindications: String? = null,
    allergens: List<String> = emptyList(),
    modifier: Modifier = Modifier,
) {
    val scaled = nutriments.forGrams(grams.toDouble())
    val portion = nutriments.servingG?.takeIf { it >= 1.0 }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = MfSpace.s4, vertical = MfSpace.s3),
    ) {
        // Рой 19.12: имя до 2 строк с «…» — 40+-символьные названия ВкусВилл
        // не сдвигают слайдер и кнопки за складку экрана.
        Text(
            name,
            style = MfText.titleMedium,
            textAlign = TextAlign.Start,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!brand.isNullOrBlank()) {
            Text(
                brand, style = MfText.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(MfSpace.s3))
        Text("Граммы: $grams", style = MfText.titleSmall)
        Slider(
            value = grams.toFloat(),
            onValueChange = { onGramsChange(it.toInt()) },
            valueRange = 0f..500f,
            steps = 499,
        )
        // Чипы-дельты ±10/25/50/100 (UI-док §2.4).
        Row(
            // Рой 19.12: завершающий Spacer(s2) — последний чип не прижимается
            // к краю вьюпорта (читается как переполнение, а не как скролл).
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
        ) {
            listOf(-100, -50, -25, -10, 10, 25, 50, 100).forEach { d ->
                FilterChip(
                    selected = false,
                    onClick = { onGramsChange((grams + d).coerceIn(0, 500)) },
                    label = { Text(if (d > 0) "+$d" else "$d") },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                )
            }
            Spacer(Modifier.width(MfSpace.s2))
        }
        if (portion != null) {
            Spacer(Modifier.height(MfSpace.s2))
            Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
                OutlinedButton(
                    onClick = { onGramsChange((grams + portion.toInt()).coerceIn(0, 500)) },
                    // Аудит-рой 17.12: weight — кнопки делят ширину, текст не
                    // сплющивается в «лесенку» на узких экранах.
                    modifier = Modifier.weight(1f).heightIn(min = MfSize.btnHit),
                ) { Text("Порция +${portion.toInt()} г", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                OutlinedButton(
                    onClick = { onGramsChange(portion.toInt().coerceAtMost(500)) },
                    modifier = Modifier.weight(1f).heightIn(min = MfSize.btnHit),
                ) { Text("1 порция", maxLines = 1) }
            }
        }
        Spacer(Modifier.height(MfSpace.s3))
        Text(
            "${scaled.kcal.toInt()} ккал · Б ${scaled.proteinG.toInt()} · " +
                "Ж ${scaled.fatG.toInt()} · У ${scaled.carbG.toInt()}",
            style = MfText.bodyLarge,
        )
        // Строка на 100 г из справочника (БЖУ/ккал) + ГИ — карточка продукта
        // (поправки владельца 17.12: «в карточке БЖУ, ГИ, калорийность»).
        Text(
            buildString {
                append(
                    "на 100 г: ${nutriments.kcal100g.toInt()} ккал · " +
                        "Б ${fmt1(nutriments.protein100g)} · Ж ${fmt1(nutriments.fat100g)}" +
                        " · У ${fmt1(nutriments.carb100g)}",
                )
                if (gi != null) append(" · ГИ $gi")
            },
            style = MfText.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // Противопоказания и аллергены — плашкой WARN, когда известны.
        if (!contraindications.isNullOrBlank()) {
            Spacer(Modifier.height(MfSpace.s2))
            ru.myfit.ui.MfWarnPlate(
                text = "Противопоказания: $contraindications",
                kind = ru.myfit.ui.MfPlateKind.WARN,
            )
        }
        if (allergens.isNotEmpty()) {
            Spacer(Modifier.height(MfSpace.s2))
            ru.myfit.ui.MfWarnPlate(
                text = "Аллергены: ${allergens.joinToString(", ") { allergenRu(it) }}",
                kind = ru.myfit.ui.MfPlateKind.WARN,
            )
        }
        Spacer(Modifier.height(MfSpace.s4))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { onAdd(grams) },
                modifier = Modifier.weight(1f).heightIn(min = MfSize.btnLargeHit),
            ) { Text("Добавить в ${meal.labelRu.lowercase()}") }
        }
        Spacer(Modifier.height(MfSpace.s2))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onScanMore,
                modifier = Modifier.heightIn(min = MfSize.btnHit),
            ) { Text("Сканировать ещё") }
            if (sessionAdded > 0) {
                Text(
                    "Сессия: +$sessionAdded",
                    style = MfText.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    // Аудит-рой 17.12: weight+Ellipsis против сплющивания.
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
    }
}

/** 1 знак после запятой, без «.0» — компактный БЖУ на 100 г. */
private fun fmt1(v: Double): String =
    if (v % 1.0 == 0.0) v.toInt().toString() else String.format(java.util.Locale.US, "%.1f", v)

/** Аллерген-ключ каталога → русская подпись (перечень enum сид-дампа). */
private fun allergenRu(key: String): String = when (key.lowercase()) {
    "beef" -> "говядина"
    "pork" -> "свинина"
    "lamb" -> "баранина"
    "goat" -> "козлятина"
    "rabbit" -> "кролик"
    "horse" -> "конина"
    "offal" -> "субпродукты"
    "chicken" -> "курица"
    "turkey" -> "индейка"
    "duck" -> "утка"
    "goose" -> "гусь"
    "quail" -> "перепёлка"
    "pigeon" -> "голубь"
    "fish" -> "рыба"
    "shellfish" -> "морепродукты"
    "squid" -> "кальмар"
    "shrimp" -> "креветки"
    "mussel" -> "мидии"
    "crab" -> "краб"
    "scallop" -> "гребешок"
    "oyster" -> "устрицы"
    "egg" -> "яйцо"
    "soy" -> "соя"
    "milk" -> "молоко"
    "gluten" -> "глютен"
    "nuts" -> "орехи"
    "peanut" -> "арахис"
    "sesame" -> "кунжут"
    "honey" -> "мёд"
    "mustard" -> "горчица"
    "celery" -> "сельдерей"
    "garlic" -> "чеснок"
    "mushroom" -> "грибы"
    "nightshade" -> "паслёновые"
    else -> key
}

/**
 * Оффер-экран MISS (ТЗ §5.3.4/§4.14): после 3 MISS подряд появляется третья
 * кнопка «Заполнить позже» (код → scan_miss_queue). «Фото этикетки» — до M5
 * disabled с подписью. Офлайн-строка — по требованию A-MINOR.
 */
@Composable
fun MissScreen(
    code: String?,
    consecutiveMisses: Int,
    isOffline: Boolean,
    onManual: () -> Unit,
    onFillLater: (() -> Unit)?,
    // Правка 19.12: название по коду из внешнего справочника (barcode-list.ru),
    // когда базы КБЖУ код не знают. null — не найдено/офлайн.
    nameHint: String? = null,
    nameHintSource: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            // Аудит-рой 17.12: встраивается в конечную высоту оверлея — без
            // скролла кнопки уезжали под навбар при крупном шрифте/3+ MISS.
            .verticalScroll(rememberScrollState())
            .padding(MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        Text("Товара нет в каталоге", style = MfText.titleLarge)
        if (code != null) {
            Text(
                "Код $code не найден ни в офлайн-срезе, ни в Open Food Facts.",
                style = MfText.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isOffline) {
            Text(
                "В офлайн-срезе не найдено — включите сеть",
                style = MfText.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        // Правка 19.12: базы КБЖУ код не знают, но внешний справочник назвал
        // товар — показываем название и ведём в ручную форму с КБЖУ.
        if (nameHint != null) {
            ru.myfit.ui.MfWarnPlate(
                "Нашли название в ${nameHintSource ?: "справочнике"}: «$nameHint». " +
                    "Калорийность и БЖУ укажите с упаковки.",
            )
        }
        // Фото этикетки — M5 (гейт LLM-vision ещё нет): disabled с подписью.
        Button(
            onClick = {},
            enabled = false,
            modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.btnLargeHit),
        ) { Text("Фото этикетки (M5)") }
        Button(
            onClick = onManual,
            modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.btnLargeHit),
        ) { Text("Вручную") }
        if (consecutiveMisses >= 3 && onFillLater != null) {
            OutlinedButton(
                onClick = onFillLater,
                modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.btnHit),
                colors = ButtonDefaults.outlinedButtonColors(),
            ) { Text("Заполнить позже") }
        }
    }
}
