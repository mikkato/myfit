package ru.myfit.catalog.ui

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
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import ru.myfit.ui.FormSection
import ru.myfit.ui.MfPlateKind
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.MfWarnPlate
import kotlinx.coroutines.launch

/**
 * Кандидат из подключённых ресурсов (каскад «Состав по названию»): локальный
 * срез каталога или ВкусВилл. [sourceRu] — человекочитаемый источник для строки.
 */
data class ResourceHitUi(
    val name: String,
    val brand: String?,
    val kcal100g: Double,
    val protein100g: Double,
    val fat100g: Double,
    val carb100g: Double,
    val sourceRu: String,
)

/** Оценка от ИИ: КБЖУ на 100 г + предупреждения модели. */
data class AiGuessUi(
    val name: String,
    val kcal100g: Double,
    val protein100g: Double,
    val fat100g: Double,
    val carb100g: Double,
    val warningsRu: List<String>,
)

/** Итог каскада: ИИ-оценка, кандидаты из ресурсов или пустота (ручной ввод). */
sealed interface GuessCascade {
    data class ByAi(val guess: AiGuessUi) : GuessCascade
    data class ByResources(val hits: List<ResourceHitUi>) : GuessCascade
    data class Nothing(val messageRu: String) : GuessCascade
}

private const val NOTHING_MANUAL_RU =
    "Не удалось определить состав автоматически. Введите калорийность и Б/ЖУ " +
        "на 100 г вручную — например, с упаковки."

/**
 * «Состав по названию» (функция владельца 15.12): название продукта → каскад
 * [onResolve] (ИИ → подключённые ресурсы → пустота) → редактируемая форма
 * КБЖУ на 100 г + граммовка → «Добавить в дневник» / «Сохранить в мои товары».
 * Экран держит только состояние ввода; сеть и БД — в suspension-колбэках хоста.
 * Оценка всегда подписана как оценка — форма редактируется до записи.
 */
@Composable
fun CompositionGuessSheet(
    aiAvailable: Boolean,
    onResolve: suspend (String) -> GuessCascade,
    onAddToDiary: (name: String, grams: Int, kcal100: Double, p: Double, f: Double, u: Double) -> Boolean,
    onSaveProduct: (name: String, kcal100: Double, p: Double, f: Double, u: Double) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var cascade by remember { mutableStateOf<GuessCascade?>(null) }
    var note by remember { mutableStateOf<String?>(null) }

    // Поля формы (на 100 г) — заполняются каскадом, редактируются всегда.
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    var carb by remember { mutableStateOf("") }
    var grams by remember { mutableStateOf("100") }
    var formError by remember { mutableStateOf<String?>(null) }
    var addedNote by remember { mutableStateOf<String?>(null) }

    fun fill(n: String, k: Double, p: Double, f: Double, c: Double) {
        if (name.isBlank()) name = n
        kcal = fmtNum(k); protein = fmtNum(p); fat = fmtNum(f); carb = fmtNum(c)
        formError = null; addedNote = null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Text("Состав по названию", style = MfText.titleLarge)
        Text(
            if (aiAvailable) {
                "Состав оценит модель ИИ; если она не подключилась — поиск в " +
                    "подключённых ресурсах; иначе введите цифры вручную."
            } else {
                "Модель ИИ не подключена — поиск в подключённых ресурсах; " +
                    "если пусто — введите цифры вручную."
            },
            style = MfText.bodySmall,
            color = ru.myfit.ui.LocalMfPalette.current.let {
                androidx.compose.ui.graphics.Color(it.onSurfaceVariant)
            },
        )
        OutlinedTextField(
            value = name, onValueChange = { name = it; cascade = null; note = null },
            label = { Text("Название продукта") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.inputHit),
        )
        Button(
            onClick = {
                if (name.isBlank()) {
                    note = "Укажите название продукта"
                    return@Button
                }
                if (busy) return@Button
                busy = true
                note = null
                scope.launch {
                    cascade = onResolve(name.trim())
                    busy = false
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.btnLargeHit),
        ) { Text(if (busy) "Определяю…" else "Определить состав") }

        note?.let { MfWarnPlate(it, kind = MfPlateKind.ERROR) }

        when (val c = cascade) {
            is GuessCascade.ByAi -> {
                MfWarnPlate("Состав оценила модель ИИ — проверьте цифры")
                c.guess.warningsRu.filter { it.isNotBlank() }.forEach { MfWarnPlate(it) }
                LaunchedEffectFill(c.guess, ::fill)
            }
            is GuessCascade.ByResources -> {
                Text("Нашлось в подключённых ресурсах — выберите:", style = MfText.titleSmall)
                c.hits.forEach { hit ->
                    OutlinedButton(
                        onClick = { fill(hit.name, hit.kcal100g, hit.protein100g, hit.fat100g, hit.carb100g) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.hitMin),
                    ) {
                        Text(
                            "${hit.name} — ${hit.kcal100g.toInt()} ккал (${hit.sourceRu})",
                            maxLines = 1,
                        )
                    }
                }
            }
            is GuessCascade.Nothing -> MfWarnPlate(c.messageRu.ifBlank { NOTHING_MANUAL_RU })
            null -> Unit
        }

        if (cascade != null || kcal.isNotBlank()) {
            FormSection(title = "На 100 г") {
                Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
                    OutlinedTextField(
                        value = kcal, onValueChange = { kcal = it; formError = null },
                        label = { Text("Ккал") }, singleLine = true,
                        modifier = Modifier.weight(1f).heightIn(min = MfSize.inputHit),
                    )
                    OutlinedTextField(
                        value = grams, onValueChange = { grams = it; formError = null },
                        label = { Text("Граммы") }, singleLine = true,
                        modifier = Modifier.weight(1f).heightIn(min = MfSize.inputHit),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
                    OutlinedTextField(
                        value = protein, onValueChange = { protein = it }, label = { Text("Б") },
                        singleLine = true, modifier = Modifier.weight(1f).heightIn(min = MfSize.inputHit),
                    )
                    OutlinedTextField(
                        value = fat, onValueChange = { fat = it }, label = { Text("Ж") },
                        singleLine = true, modifier = Modifier.weight(1f).heightIn(min = MfSize.inputHit),
                    )
                    OutlinedTextField(
                        value = carb, onValueChange = { carb = it }, label = { Text("У") },
                        singleLine = true, modifier = Modifier.weight(1f).heightIn(min = MfSize.inputHit),
                    )
                }
            }
            formError?.let { MfWarnPlate(it, kind = MfPlateKind.ERROR) }
            addedNote?.let { MfWarnPlate(it) }
            Button(
                onClick = {
                    val parsed = parseForm(name, kcal, protein, fat, carb, grams)
                    if (parsed == null) {
                        formError = "Заполните название, ккал и граммы — числа больше нуля"
                        return@Button
                    }
                    val (n, g, k, p, f, u) = parsed
                    formError = if (onAddToDiary(n, g, k, p, f, u)) {
                        addedNote = "Добавлено в дневник: ${n} — ${fmtNum(k * g / 100.0)} ккал"
                        null
                    } else "Не удалось добавить запись"
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.btnLargeHit),
            ) { Text("Добавить в дневник") }
            OutlinedButton(
                onClick = {
                    val parsed = parseForm(name, kcal, protein, fat, carb, grams)
                    if (parsed == null) {
                        formError = "Заполните название, ккал и граммы — числа больше нуля"
                        return@OutlinedButton
                    }
                    val (n, _, k, p, f, u) = parsed
                    formError = if (onSaveProduct(n, k, p, f, u)) {
                        addedNote = "Сохранено в мои товары: $n"
                        null
                    } else "Не удалось сохранить товар"
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = MfSize.btnHit),
            ) { Text("Сохранить в мои товары") }
        }
        Spacer(Modifier.height(MfSpace.s4))
    }
}

/** Заполнение формы из ИИ-оценки (один раз на каскад). */
@Composable
private fun LaunchedEffectFill(guess: AiGuessUi, fill: (String, Double, Double, Double, Double) -> Unit) {
    androidx.compose.runtime.LaunchedEffect(guess) {
        fill(guess.name, guess.kcal100g, guess.protein100g, guess.fat100g, guess.carb100g)
    }
}

/** name, grams, kcal100, p, f, u — или null при невалидном вводе. */
private fun parseForm(
    name: String, kcal: String, protein: String, fat: String, carb: String, grams: String,
): ParsedForm? {
    val k = kcal.replace(',', '.').toDoubleOrNull() ?: return null
    val g = grams.replace(',', '.').toDoubleOrNull()?.toInt() ?: return null
    if (name.isBlank() || k <= 0.0 || g <= 0) return null
    val p = protein.replace(',', '.').toDoubleOrNull() ?: 0.0
    val f = fat.replace(',', '.').toDoubleOrNull() ?: 0.0
    val u = carb.replace(',', '.').toDoubleOrNull() ?: 0.0
    return ParsedForm(name.trim(), g, k, p, f, u)
}

private data class ParsedForm(
    val name: String, val grams: Int, val kcal: Double,
    val protein: Double, val fat: Double, val carb: Double,
)

/** Число для поля формы: целые без хвоста, дробные — с одним знаком. */
private fun fmtNum(v: Double): String {
    val r = Math.round(v).toDouble()
    return if (v == r) r.toInt().toString()
    else String.format(java.util.Locale.US, "%.1f", v)
}
