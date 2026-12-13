package ru.myfit.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import ru.myfit.ui.glassCard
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
import ru.myfit.model.ageYears
import ru.myfit.model.Sex
import ru.myfit.nutrition.GoalSuggestion
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlin.math.roundToInt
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
    // ── Секция «Цели» (Поправки v1.3 §B-1): текущие значения целей для предзаполнения ──
    /** profiles.goal_weight_kg (UPDATE-метод репозитория, не save()). */
    initialGoalWeightKg: Double? = null,
    /** SettingsKv goal_kcal_override_kcal (ProfileGoals в :core:data). */
    initialGoalKcal: Int? = null,
    /** SettingsKv goal_burn_override_kcal. */
    initialGoalBurnKcal: Int? = null,
    /** Активные ккал дня из steps_daily (nullable — в рекомендацию ляжет пометка). */
    stepsActiveKcal: Int? = null,
    /**
     * Запись целей после успешного сохранения профиля (:app: profileExists
     * гарантирован — save() отработал первым). Порядок вызовов: onSave →
     * onSaveGoals → onSaved (цель веса — ProfileRepository.updateGoalWeight,
     * ккал/затраты — ProfileGoals KV; §B-4).
     */
    onSaveGoals: (targetWeightKg: Double?, targetKcal: Int?, targetBurnKcal: Int?) -> Unit = { _, _, _ -> },
    // ── Слот ИИ-уточнения (шаг 2, wire'ит :app; engine оттуда недоступен) ────
    /** Русская строка-комментарий ИИ (null — слот не рисуется; офлайн — null). */
    aiSuggestion: String? = null,
    /**
     * Тап «Принять» в слоте ИИ: форма подставляет рекомендации в поля и зовёт
     * колбэк с локальными числами [targetKcal]/[burnKcal]; замыкание :app
     * применяет собственные ИИ-числа через гейты §B-3 (propose ±20 %, пол)
     * и пишет их в ProfileGoals. Молчаливой подмены чисел ИИ нет.
     */
    onApplyAi: ((targetKcal: Int, burnKcal: Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    var sex by rememberSaveable { mutableStateOf(initial?.sex ?: Sex.FEMALE) }
    var birthDate by rememberSaveable { mutableStateOf(initial?.birthDate ?: "") }
    var nameText by rememberSaveable { mutableStateOf(initial?.name ?: "") }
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
    // ── Состояние секции «Цели» (v1.3 §B-1): numeric держим String-канонами ──
    // heightCm/deltaPct (поверток-безопасность rememberSaveable); пустое = null.
    var goalWeightText by rememberSaveable {
        mutableStateOf(initialGoalWeightKg?.let { formatKg(it) } ?: "")
    }
    var goalKcalText by rememberSaveable { mutableStateOf(initialGoalKcal?.toString() ?: "") }
    var goalBurnText by rememberSaveable { mutableStateOf(initialGoalBurnKcal?.toString() ?: "") }
    var activityHelpOpen by rememberSaveable { mutableStateOf(false) }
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
        // Заголовок «Профиль» даёт шапка MfOverlayScreen (с крестом) — внутренний дубль убран.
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
        FormSection("Основные") {
            OutlinedTextField(
                value = nameText,
                onValueChange = { nameText = it },
                label = { Text("Имя (для приветствия и отчётов)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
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
        }
        FormSection("Активность") {
            // ── Пояснение нагрузки по правке владельца 13.12: графический
            //    глиф ui3_help (кольцо + знак) в кнопке 48dp, текст-подпись. ──
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MfSpace.s1),
            ) {
                TextButton(
                    onClick = { activityHelpOpen = !activityHelpOpen },
                    modifier = Modifier.heightIn(min = MfSize.hitMin),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MfSpace.s2),
                    ) {
                        MfGlyph(
                            glyph = MfGlyph.help,
                            desc = "Пояснение уровней активности",
                            size = MfSize.tabIcon,
                        )
                        Text(if (activityHelpOpen) "Скрыть пояснение" else "Что означают уровни?")
                    }
                }
            }
            if (activityHelpOpen) {
                ActivityLevel.entries.forEach { level ->
                    Text(
                        "${level.labelRu} (×${level.factor}) — ${ProfileFormLogic.activityHelpRu(level)}",
                        style = MfText.bodySmall,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
            }
            ChipFlowRow(options = ActivityLevel.entries, selected = activity,
                labelOf = { "${it.labelRu} (×${it.factor})" },
                onPick = { picked -> activity = picked ?: activity })
        }
        FormSection("Цель") {
            ChipFlowRow(options = Goal.entries, selected = goal,
                labelOf = { it.labelRu },
                onPick = { picked -> goal = picked ?: goal })
            OutlinedTextField(
                value = deltaPct,
                onValueChange = { deltaPct = it },
                label = { Text("Коррекция нормы, % (−25…+20)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // ── Секция «Анкета» (ТЗ §4.8 v1.2, необязательна) ────────────────────
        FormSection("Анкета для точных оценок (необязательно)") {
            Text(
                "Заполняйте пошагово — пустые поля не сохраняются",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
            Question("Тип активности")
            ChipFlowRow(options = ActivityType.entries, selected = activityType,
                labelOf = { it.labelRu }, onPick = { activityType = it })
            StepperRow(
                label = "Приёмов пищи в день",
                value = mealFreq, min = 2, max = 6, unit = "",
                onValue = { mealFreq = it },
            )
            Question("Перекусы")
            ChipFlowRow(options = SnackHabit.entries, selected = snackHabit,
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
            Question("Алкоголь")
            ChipFlowRow(options = Alcohol.entries, selected = alcohol,
                labelOf = { it.labelRu }, onPick = { alcohol = it })
            Question("Курение")
            ChipFlowRow(options = Smoking.entries, selected = smoking,
                labelOf = { it.labelRu }, onPick = { smoking = it })
            Question("Стиль питания")
            ChipFlowRow(options = DietStyle.entries, selected = dietStyle,
                labelOf = { it.labelRu }, onPick = { dietStyle = it })
            Question("Готовка")
            ChipFlowRow(options = CookingStyle.entries, selected = cookingStyle,
                labelOf = { it.labelRu }, onPick = { cookingStyle = it })
            OutlinedTextField(
                value = foodDislikes,
                onValueChange = { foodDislikes = it },
                label = { Text("Нелюбимые продукты (через запятую)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Question("Типичные блюда")
            if (meals.isNotEmpty()) {
                ChipFlowRow(options = meals, selected = null,
                    labelOf = { it },
                    onPick = { meal ->
                        mealsJoined = meals.filter { it != meal }.joinToString("\u0001")
                    })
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
        }

        // ── Секция «Цели» (Поправки v1.3 §B-1): три nullable-поля + локальные
        //    рекомендации GoalSuggestion (всегда, офлайн) + слот ИИ-уточнения ──
        val goalsDraft = ProfileFormLogic.validateGoals(
            weightText = goalWeightText, kcalText = goalKcalText, burnText = goalBurnText,
        )
        FormSection("Цели (необязательно)") {
        // Локальная рекомендация по ТЕКУЩИМ полям анкеты (не только initial):
        // правки «Основные» сразу видны в подсказках. null — данных мало.
        val suggestion = remember(
            sex, birthDate, heightCm, activity, goal,
            lastWeightKg, goalWeightText, stepsActiveKcal,
        ) {
            ProfileFormLogic.suggestGoals(
                sex = sex, birthDate = birthDate, heightCmText = heightCm,
                activity = activity, goal = goal,
                initial = initial, lastWeightKg = lastWeightKg,
                goalWeightText = goalWeightText, stepsActiveKcal = stepsActiveKcal,
            )
        }
        GoalField(
            label = "Целевой вес, кг",
            value = goalWeightText,
            onValueChange = { goalWeightText = it },
            invalid = goalWeightText.isNotBlank() && goalsDraft.weightKg == null,
            // Рекомендации «с нуля» для веса нет (цель задаёт пользователь);
            // подсказка = принятое формой значение + безопасный темп/срок.
            suggestion = suggestion?.targetWeightKg?.let { formatKg(it) },
            suggestionSuffix = suggestion?.let { s ->
                s.weeklyRateKg?.let {
                    "темп $it кг/нед" + (s.weeksToTarget?.let { w -> ", срок $w нед" } ?: "")
                }
            },
            onPickSuggestion = { suggestion?.targetWeightKg?.let { goalWeightText = formatKg(it) } },
        )
        GoalField(
            label = "Целевая калорийность, ккал/сут",
            value = goalKcalText,
            onValueChange = { goalKcalText = it },
            invalid = goalKcalText.isNotBlank() && goalsDraft.kcal == null,
            suggestion = suggestion?.targetKcal?.toString(),
            suggestionSuffix = suggestion?.maintainKcal?.let { "поддержание $it ккал" },
            onPickSuggestion = { suggestion?.let { goalKcalText = it.targetKcal.toString() } },
        )
        GoalField(
            label = "Целевые затраты, ккал/сут",
            value = goalBurnText,
            onValueChange = { goalBurnText = it },
            invalid = goalBurnText.isNotBlank() && goalsDraft.burnKcal == null,
            suggestion = suggestion?.burnKcal?.toString(),
            suggestionSuffix = null,
            onPickSuggestion = { suggestion?.let { goalBurnText = it.burnKcal.toString() } },
        )
        suggestion?.notes?.forEach { note ->
            Text(
                note,
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
        }
        if (aiSuggestion != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MfSize.hitMin)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(MfSpace.s2))
                    .background(Color(palette.surfaceContainer))
                    .padding(MfSpace.s3),
                verticalArrangement = Arrangement.spacedBy(MfSpace.s1),
            ) {
                Text("Уточнение ИИ", style = MfText.titleMedium)
                Text(aiSuggestion, style = MfText.bodyMedium)
                if (onApplyAi != null && suggestion != null) {
                    TextButton(
                        onClick = {
                            goalKcalText = suggestion.targetKcal.toString()
                            goalBurnText = suggestion.burnKcal.toString()
                            onApplyAi(suggestion.targetKcal, suggestion.burnKcal)
                        },
                        modifier = Modifier.heightIn(min = MfSize.hitMin),
                    ) { Text("Принять") }
                }
            }
        }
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
                    nameText = nameText,
                )
                if (profile == null) {
                    error = "Проверьте поля: дата ГГГГ-ММ-ДД, рост 100–250 см, дельта −25…+20."
                } else if (goalWeightText.isNotBlank() && goalsDraft.weightKg == null) {
                    error = "Проверьте целевой вес: число 20–400 кг."
                } else if (goalKcalText.isNotBlank() && goalsDraft.kcal == null) {
                    error = "Проверьте целевую калорийность: целое число ккал."
                } else if (goalBurnText.isNotBlank() && goalsDraft.burnKcal == null) {
                    error = "Проверьте целевые затраты: целое число ккал."
                } else {
                    error = null
                    onSave(profile)
                    // Цели — отдельным колбэком (§B-4): после save() профиль
                    // точно есть, UPDATE goal_weight_kg и KV-запись безопасны.
                    onSaveGoals(goalsDraft.weightKg, goalsDraft.kcal, goalsDraft.burnKcal)
                    onSaved()
                }
            }) { Text("Сохранить") }
        }
        // Воздух под центральный FAB 56 + навбар: иначе последняя секция/кнопка
        // уезжает под плавающую кнопку (правка владельца 13.12 «всё разъехалось»).
        Spacer(Modifier.height(MfSize.fabSize + MfSpace.s8))
    }
}

/**
 * Поле цели (nullable) + строка-подсказка «Рекомендует приложение» (тап =
 * подставить значение; подпись «по вашим параметрам»). hitMin — зона тапа
 * подсказки (хит-зона UI-DOC §1). Числовая валидация — у вызывающего
 * (`invalid` → красная подпись ошибки не нужна: единая строка error внизу).
 */
@Composable
private fun GoalField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    invalid: Boolean,
    suggestion: String?,
    suggestionSuffix: String?,
    onPickSuggestion: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = invalid,
        modifier = Modifier.fillMaxWidth(),
    )
    if (suggestion != null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MfSize.hitMin)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(MfSpace.s2))
                .clickable(onClick = onPickSuggestion)
                .padding(MfSpace.s1),
        ) {
            Text(
                "Рекомендует приложение: $suggestion" +
                    (suggestionSuffix?.let { " ($it)" } ?: ""),
                style = MfText.bodySmall,
                color = Color(LocalMfPalette.current.primary),
            )
            Text(
                "по вашим параметрам",
                style = MfText.bodySmall,
                color = Color(LocalMfPalette.current.onSurfaceVariant),
            )
        }
    }
}

/**
 * Стеклянная секция формы (тот же стиль, что группы в «Настройках»):
 * заголовок + контент в одной карточке, вертикальный воздух между элементами.
 */
@Composable
private fun FormSection(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glassCard()
            .padding(MfSpace.s3),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s2),
    ) {
        Text(title, style = MfText.titleMedium)
        content()
    }
}

/** Вопрос анкеты внутри секции — крупнее подписей, мельче заголовков секций. */
@Composable
private fun Question(text: String) {
    Text(text, style = MfText.titleSmall)
}

/**
 * Поток чипов одиночного выбора (перенос по ширине — Row с 5+ чипами
 * на узких экранах залезал за край). Повторный тап снимает выбор, если
 * [selected] совпал (для мультивыборных списков передавайте selected = null).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipFlowRow(
    options: Iterable<T>,
    selected: T?,
    labelOf: (T) -> String,
    onPick: (T?) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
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
        nameText: String? = null,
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
            name = nameText?.trim()?.takeIf { it.isNotEmpty() },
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

    /**
     * Пояснение уровня КФА для кнопки «(?)» в анкете (правка владельца 13.12):
     * что означает уровень в бытовых терминах + ориентир по шагам. Тексты
     * русские, покрытие всех 5 уровней — host-тест (шаги: цель приложения
     * 8000, ТЗ §9.1 — градации вокруг неё). Факторы — замороженная шкала
     * ActivityLevel (1.4/1.55/1.7/2.0/2.4, Norms.kt:51-55).
     */
    fun activityHelpRu(level: ActivityLevel): String = when (level) {
        ActivityLevel.LOW ->
            "сидячая работа, почти нет движения, меньше ~4000 шагов в день"
        ActivityLevel.LIGHT ->
            "сидячая работа с короткими прогулками, ~4000–6000 шагов в день"
        ActivityLevel.MODERATE ->
            "активная работа или регулярные тренировки 2–3 раза в неделю, ~6000–9000 шагов"
        ActivityLevel.HIGH ->
            "физический труд или ежедневные тренировки, ~9000–12000 шагов в день"
        ActivityLevel.VERY_HIGH ->
            "тяжёлый физический труд или спортивная подготовка, больше ~12000 шагов"
    }

    /**
     * Разбор трёх nullable-полей секции «Цели» (Поправки v1.3 §B-1).
     * Пустая строка = null (цель снята). Целевой вес — 20..400 кг (CHECK
     * weight_log схемы V01; запятая допустима как в WeightTrend.parseKg);
     * ккал-поля — целые 500..10000 (пол РПП ниже не пускает и рекомендация,
     * и нормы; верх — правдоподобный потолок). Неформат при НЕпустом вводе →
     * соответствующее поле null (UI красит isError и блокит сохранение).
     */
    data class GoalsDraft(
        val weightKg: Double?,
        val kcal: Int?,
        val burnKcal: Int?,
    )

    fun validateGoals(weightText: String, kcalText: String, burnText: String): GoalsDraft =
        GoalsDraft(
            weightKg = weightText.trim().takeIf { it.isNotEmpty() }?.let { raw ->
                raw.replace(',', '.').toDoubleOrNull()?.takeIf { it in 20.0..400.0 }
            },
            kcal = parseKcal(kcalText),
            burnKcal = parseKcal(burnText),
        )

    private fun parseKcal(raw: String): Int? =
        raw.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()?.takeIf { it in 500..10000 }

    /**
     * Локальная рекомендация по текущим полям формы ([GoalSuggestion.suggest],
     * Поправки v1.3 §B-2 + правка владельца 13.12: цели — ТОЛЬКО абсолютные
     * значения). Процентная дельта (поле «Коррекция нормы, %») в контуре целей
     * НЕ участвует — для расчёта берётся дефолт цели LOSS −15 / MAINTAIN 0 /
     * GAIN +10 (ТЗ §4.8), вывод — абсолютные ккал/сут и кг. Поле «Коррекция»
     * в «Основных» живёт своей жизнью (save() пишет его как есть).
     * null — данных мало: нет взвешивания или основные поля ещё невалидны.
     */
    fun suggestGoals(
        sex: Sex,
        birthDate: String,
        heightCmText: String,
        activity: ActivityLevel,
        goal: Goal,
        initial: Profile?,
        lastWeightKg: Double?,
        goalWeightText: String,
        stepsActiveKcal: Int?,
        today: String = LocalDate.now().toString(),
    ): GoalSuggestion? {
        if (lastWeightKg == null) return null
        val profile = buildProfile(
            sex = sex, birthDate = birthDate, heightCmText = heightCmText,
            activity = activity, goal = goal,
            deltaPctText = defaultDeltaPct(goal).toString(),
            initial = initial, nowMs = 0L,
        ) ?: return null
        val age = runCatching { ageYears(profile.birthDate, today) }.getOrNull() ?: return null
        val targetW = goalWeightText.trim().takeIf { it.isNotEmpty() }
            ?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it in 20.0..400.0 }
        return GoalSuggestion.suggest(
            profile = profile,
            weightKg = lastWeightKg,
            ageYears = age,
            targetWeightKg = targetW,
            stepsActiveKcal = stepsActiveKcal,
        )
    }
}

/** Ккг-число без хвостового «.0» (75.0 → «75», 75.5 → «75,5» — русская запятая). */
internal fun formatKg(value: Double): String =
    if (value == value.roundToInt().toDouble()) value.roundToInt().toString()
    else value.toString().replace('.', ',')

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