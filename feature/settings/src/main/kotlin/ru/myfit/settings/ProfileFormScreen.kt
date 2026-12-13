package ru.myfit.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import ru.myfit.model.ActivityLevel
import ru.myfit.model.ActivityType
import ru.myfit.model.Alcohol
import ru.myfit.model.BfSource
import ru.myfit.model.CookingStyle
import ru.myfit.model.DietStyle
import ru.myfit.model.Formula
import ru.myfit.model.Goal
import ru.myfit.model.Profile
import ru.myfit.model.SnackHabit
import ru.myfit.model.Smoking
import ru.myfit.model.Sex
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.json.JSONArray
import org.json.JSONException

/**
 * Форма профиля (ТЗ §9.1.2, UI-DOC §3.2) в ДВЕ секции одной прокручиваемой
 * формы: «Основные» (пол/дата/рост/активность-КФА/цель/дельта) и «Анкета»
 * (ТЗ §4.8 v1.2 — анкета владельца 13.12: тип активности, типичные блюда,
 * приёмы пищи, перекусы, вода, сон, алкоголь, курение, диет-стиль, нелюбимые
 * продукты, стиль готовки). Все поля анкеты необязательны — «Сохранить»
 * валидирует только основные, анкету пишет как есть (пустое → NULL).
 * Сохранение — колбэком [onSave] (ProfileRepository.save в :app).
 * Формула/BF/override/шаг сохраняются AS IS из [initial] (редакторы M3/M5).
 * Чистая сборка модели — [ProfileFormLogic.buildProfile] (host-тест).
 */
@Composable
fun ProfileFormScreen(
    initial: Profile?,
    lastWeightKg: Double?,
    onSave: (Profile) -> Unit,
    onSaved: () -> Unit,
    /** Фото профиля (:app грузит Bitmap из AvatarStore; null — показывать глиф). */
    avatar: android.graphics.Bitmap? = null,
    /** Стандартный диалог камеры (TakePicture — проводка в :app). */
    onPickCamera: () -> Unit = {},
    /** Стандартный выбор файла (GetContent image-mimetypes — проводка в :app). */
    onPickFile: () -> Unit = {},
    /** Убрать фото (аватар вернётся к глифу). */
    onClearAvatar: () -> Unit = {},
    /** Русская строка ошибки установки фото (null — без ошибки). */
    avatarError: String? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    var sex by rememberSaveable { mutableStateOf(initial?.sex ?: Sex.FEMALE) }
    var birthDate by rememberSaveable { mutableStateOf(initial?.birthDate ?: "") }
    var heightCm by rememberSaveable { mutableStateOf(initial?.heightCm?.toString() ?: "") }
    var activity by rememberSaveable { mutableStateOf(initial?.activity ?: ActivityLevel.LIGHT) }
    var goal by rememberSaveable { mutableStateOf(initial?.goal ?: Goal.MAINTAIN) }
    var deltaPct by rememberSaveable { mutableStateOf((initial?.kcalDeltaPct ?: 0).toString()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    // ── Состояние анкеты (v1.2): всё необязательно, null = не отвечено ───────
    var activityType by rememberSaveable { mutableStateOf(initial?.activityType) }
    var snackHabit by rememberSaveable { mutableStateOf(initial?.snackHabit) }
    var alcohol by rememberSaveable { mutableStateOf(initial?.alcohol) }
    var smoking by rememberSaveable { mutableStateOf(initial?.smoking) }
    var dietStyle by rememberSaveable { mutableStateOf(initial?.dietStyle) }
    var cookingStyle by rememberSaveable { mutableStateOf(initial?.cookingStyle) }
    var mealFreq by rememberSaveable { mutableStateOf(initial?.mealFreq) }
    var waterCups by rememberSaveable { mutableStateOf(initial?.waterCups) }
    var sleepHours by rememberSaveable { mutableStateOf(initial?.sleepHours) }
    var foodDislikes by rememberSaveable { mutableStateOf(initial?.foodDislikes ?: "") }
    var mealDraft by rememberSaveable { mutableStateOf("") }
    // Список блюд хранится склеенным по сепаратору — rememberSaveable без
    // listSaver (делегат MutableList не инферится compose-плагином).
    var mealsJoined by rememberSaveable {
        mutableStateOf((initial?.typicalMeals ?: emptyList()).joinToString("\u0001"))
    }
    val meals = if (mealsJoined.isEmpty()) emptyList() else mealsJoined.split('\u0001')

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        Text("Профиль", style = MfText.titleLarge)

        // ── Фото профиля: круглый аватар + стандартные диалоги камеры/файла ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s3),
        ) {
            if (avatar != null) {
                androidx.compose.foundation.Image(
                    bitmap = avatar.asImageBitmap(),
                    contentDescription = "Фото профиля",
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color(palette.surfaceContainer)),
                )
            } else {
                // Фолбэк — авторский глиф профиля (доктрина: без растров-заглушек).
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color(palette.surfaceContainer)),
                    contentAlignment = Alignment.Center,
                ) {
                    ru.myfit.ui.MfGlyph(
                        glyph = MfGlyph.profile,
                        desc = "Аватар по умолчанию",
                        size = 32.dp,
                        tint = Color(palette.primary),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(MfSpace.s1)) {
                Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s1)) {
                    TextButton(onClick = onPickCamera, modifier = Modifier.heightIn(min = MfSize.hitMin)) {
                        Text("Снять фото")
                    }
                    TextButton(onClick = onPickFile, modifier = Modifier.heightIn(min = MfSize.hitMin)) {
                        Text("Из файлов")
                    }
                }
                if (avatar != null) {
                    TextButton(onClick = onClearAvatar, modifier = Modifier.heightIn(min = MfSize.hitMin)) {
                        Text(
                            "Удалить фото",
                            color = Color(palette.onSurfaceVariant),
                            style = MfText.bodyMedium,
                        )
                    }
                }
                avatarError?.let { msg ->
                    Text(
                        msg,
                        style = MfText.bodySmall,
                        color = Color(palette.bannerErrText),
                    )
                }
            }
        }

        // ── Секция «Основные» ────────────────────────────────────────────────
        Text("Основные", style = MfText.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
            Sex.entries.forEach { s ->
                FilterChip(
                    selected = sex == s,
                    onClick = { sex = s },
                    label = { Text(if (s == Sex.MALE) "Мужской" else "Женский") },
                )
            }
        }
        OutlinedTextField(
            value = birthDate,
            onValueChange = { birthDate = it },
            label = { Text("Дата рождения (ГГГГ-ММ-ДД)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = heightCm,
            onValueChange = { heightCm = it },
            label = { Text("Рост, см") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = if (lastWeightKg != null) "Вес: ${lastWeightKg} кг (последнее взвешивание)"
            else "Вес ещё не записан — норма посчитается после первого взвешивания",
            style = MfText.bodyMedium,
            color = Color(palette.onSurfaceVariant),
        )
        Text("Активность", style = MfText.titleMedium)
        ActivityLevel.entries.forEach { level ->
            FilterChip(
                selected = activity == level,
                onClick = { activity = level },
                label = { Text("${level.labelRu} (×${level.factor})") },
            )
        }
        Text("Цель", style = MfText.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
            Goal.entries.forEach { g ->
                FilterChip(
                    selected = goal == g,
                    onClick = { goal = g },
                    label = { Text(g.labelRu) },
                )
            }
        }
        OutlinedTextField(
            value = deltaPct,
            onValueChange = { deltaPct = it },
            label = { Text("Коррекция нормы, % (−25…+20)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        // ── Секция «Анкета» (ТЗ §4.8 v1.2, необязательна) ────────────────────
        Text("Анкета для точных оценок (необязательно)", style = MfText.titleMedium)
        Text(
            "Заполняйте пошагово — пустые поля не сохраняются",
            style = MfText.bodySmall,
            color = Color(palette.onSurfaceVariant),
        )
        Text("Тип активности", style = MfText.titleMedium)
        ChipRow(options = ActivityType.entries, selected = activityType,
            labelOf = { it.labelRu }, onPick = { activityType = it })
        StepperRow(
            label = "Приёмов пищи в день",
            value = mealFreq, min = 2, max = 6, unit = "",
            onValue = { mealFreq = it },
        )
        Text("Перекусы", style = MfText.titleMedium)
        ChipRow(options = SnackHabit.entries, selected = snackHabit,
            labelOf = { it.labelRu }, onPick = { snackHabit = it })
        StepperRow(
            label = "Вода, стаканов в день",
            value = waterCups, min = 0, max = 15, unit = "",
            onValue = { waterCups = it },
        )
        StepperRow(
            label = "Сон",
            value = sleepHours, min = 0, max = 14, unit = "часов",
            onValue = { sleepHours = it },
        )
        Text("Алкоголь", style = MfText.titleMedium)
        ChipRow(options = Alcohol.entries, selected = alcohol,
            labelOf = { it.labelRu }, onPick = { alcohol = it })
        Text("Курение", style = MfText.titleMedium)
        ChipRow(options = Smoking.entries, selected = smoking,
            labelOf = { it.labelRu }, onPick = { smoking = it })
        Text("Стиль питания", style = MfText.titleMedium)
        ChipRow(options = DietStyle.entries, selected = dietStyle,
            labelOf = { it.labelRu }, onPick = { dietStyle = it })
        Text("Готовка", style = MfText.titleMedium)
        ChipRow(options = CookingStyle.entries, selected = cookingStyle,
            labelOf = { it.labelRu }, onPick = { cookingStyle = it })
        OutlinedTextField(
            value = foodDislikes,
            onValueChange = { foodDislikes = it },
            label = { Text("Нелюбимые продукты (через запятую)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Типичные блюда", style = MfText.titleMedium)
        if (meals.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
                meals.forEach { meal ->
                    FilterChip(
                        selected = true,
                        onClick = {
                            mealsJoined = meals.filter { it != meal }.joinToString("\u0001")
                        },
                        label = { Text(meal) },
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = mealDraft,
                onValueChange = { mealDraft = it },
                label = { Text("Блюдо") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = {
                val merged = meals.toMutableList()
                ProfileFormLogic.parseMealInput(mealDraft).forEach { m ->
                    if (m !in merged) merged.add(m)
                }
                mealsJoined = merged.joinToString("\u0001")
                mealDraft = ""
            }) { Text("Добавить") }
        }

        // ── Единая кнопка сохранения: валидация только основных полей ────────
        if (error != null) {
            Text(error!!, style = MfText.bodySmall, color = Color(palette.bannerErrText))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
            Button(onClick = {
                val profile = ProfileFormLogic.buildProfile(
                    sex = sex, birthDate = birthDate, heightCmText = heightCm,
                    activity = activity, goal = goal, deltaPctText = deltaPct,
                    initial = initial, nowMs = System.currentTimeMillis(),
                    activityType = activityType,
                    typicalMeals = meals.toList(),
                    mealFreq = mealFreq,
                    snackHabit = snackHabit,
                    waterCups = waterCups,
                    sleepHours = sleepHours,
                    alcohol = alcohol,
                    smoking = smoking,
                    dietStyle = dietStyle,
                    foodDislikes = foodDislikes,
                    cookingStyle = cookingStyle,
                )
                if (profile == null) {
                    error = "Проверьте поля: дата ГГГГ-ММ-ДД, рост 100–250 см, дельта −25…+20."
                } else {
                    error = null
                    onSave(profile)
                    onSaved()
                }
            }) { Text("Сохранить") }
        }
        Spacer(Modifier.height(MfSpace.s6))
    }
}

/** Поток чипов одиночного выбора (Enum.entries, повторный тап снимает выбор). */
@Composable
private fun <T> ChipRow(
    options: Iterable<T>,
    selected: T?,
    labelOf: (T) -> String,
    onPick: (T?) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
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
private fun StepperRow(
    label: String,
    value: Int?,
    min: Int,
    max: Int,
    unit: String,
    onValue: (Int?) -> Unit,
) {
    Row(
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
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
 * Чистая сборка [Profile] из полей формы (host-тестируется без Compose).
 * Не-формовые поля (bodyFatPct/bfSource/formula/stride/targetKcalOverride)
 * сохраняются из [initial] AS IS, чтобы редакторы M3/M5 не затирались формой M3.
 * Поля анкеты (v1.2) пишутся как есть: null/пустой список/пустая строка → null
 * (валидация анкеты не блокирует сохранение основных полей).
 */
object ProfileFormLogic {

    private val BIRTH_RE = Regex("""\d{4}-\d{2}-\d{2}""")

    fun buildProfile(
        sex: Sex,
        birthDate: String,
        heightCmText: String,
        activity: ActivityLevel,
        goal: Goal,
        deltaPctText: String,
        initial: Profile?,
        nowMs: Long,
        activityType: ActivityType? = null,
        typicalMeals: List<String> = emptyList(),
        mealFreq: Int? = null,
        snackHabit: SnackHabit? = null,
        waterCups: Int? = null,
        sleepHours: Int? = null,
        alcohol: Alcohol? = null,
        smoking: Smoking? = null,
        dietStyle: DietStyle? = null,
        foodDislikes: String? = null,
        cookingStyle: CookingStyle? = null,
    ): Profile? {
        val birth = birthDate.trim()
        if (!BIRTH_RE.matches(birth)) return null
        val parsed = try {
            LocalDate.parse(birth)
        } catch (_: DateTimeParseException) {
            return null
        }
        if (parsed.isAfter(LocalDate.now()) || parsed.year < 1900) return null
        val height = heightCmText.trim().toDoubleOrNull() ?: return null
        if (height !in 100.0..250.0) return null
        val delta = deltaPctText.trim().toIntOrNull() ?: return null
        if (delta !in -25..20) return null
        return Profile(
            sex = sex,
            birthDate = birth,
            heightCm = height,
            activity = activity,
            bodyFatPct = initial?.bodyFatPct,
            bfSource = initial?.bfSource ?: BfSource.MANUAL,
            formula = initial?.formula ?: Formula.AUTO,
            goal = goal,
            kcalDeltaPct = delta,
            strideCm = initial?.strideCm,
            targetKcalOverride = initial?.targetKcalOverride,
            activityType = activityType,
            typicalMeals = typicalMeals.takeIf { it.isNotEmpty() },
            mealFreq = mealFreq,
            snackHabit = snackHabit,
            waterCups = waterCups,
            sleepHours = sleepHours,
            alcohol = alcohol,
            smoking = smoking,
            dietStyle = dietStyle,
            foodDislikes = foodDislikes?.trim()?.takeIf { it.isNotEmpty() },
            cookingStyle = cookingStyle,
            updatedAt = nowMs,
        )
    }

    /** Поле «Блюдо» → список блюд: CSV-ввод, trim, отсечение пустых и дублей. */
    fun parseMealInput(raw: String): List<String> =
        raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /**
     * Список блюд → JSON-массив для profiles.typical_meals (org.json —
     * compileOnly-паттерн модуля, как :core:catalog). Пустой список → null
     * (пустая анкета не пишется). Битый вход не ждём — список собран из UI,
     * но JSONException гасим в null по канону ProfileRepository.parseMealsJson.
     */
    fun mealsToJsonOrNull(meals: List<String>): String? {
        if (meals.isEmpty()) return null
        return runCatching {
            val arr = JSONArray()
            meals.forEach { arr.put(it) }
            arr.toString()
        }.getOrElse {
            if (it is JSONException) null else throw it
        }
    }

    /** Дефолтная дельта при смене цели (ТЗ §4.8): LOSS −15 / MAINTAIN 0 / GAIN +10. */
    fun defaultDeltaPct(goal: Goal): Int = when (goal) {
        Goal.LOSS -> -15
        Goal.MAINTAIN -> 0
        Goal.GAIN -> 10
    }
}

private val Goal.labelRu: String
    get() = when (this) {
        Goal.LOSS -> "Похудение"
        Goal.MAINTAIN -> "Поддержание"
        Goal.GAIN -> "Набор"
    }

private val ActivityLevel.labelRu: String
    get() = when (this) {
        ActivityLevel.LOW -> "Минимальная"
        ActivityLevel.LIGHT -> "Лёгкая"
        ActivityLevel.MODERATE -> "Средняя"
        ActivityLevel.HIGH -> "Высокая"
        ActivityLevel.VERY_HIGH -> "Очень высокая"
    }
