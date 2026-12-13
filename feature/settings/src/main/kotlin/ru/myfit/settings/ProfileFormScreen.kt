package ru.myfit.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.model.ActivityLevel
import ru.myfit.model.BfSource
import ru.myfit.model.Formula
import ru.myfit.model.Goal
import ru.myfit.model.Profile
import ru.myfit.model.Sex
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Форма профиля (ТЗ §9.1.2, UI-DOC §3.2): пол, дата рождения, рост, вес
 * (последняя запись weight_log — на просмотр, правка веса — экран веса далее),
 * активность, цель, дельта %. Сохранение — колбэком [onSave] (ProfileRepository.save
 * в :app). Формула/BF/override/шаг сохраняются AS IS из [initial] (редакторы — M3/M5).
 * Чистая сборка модели — [ProfileFormLogic.buildProfile] (host-тест ProfileFormLogicTest).
 */
@Composable
fun ProfileFormScreen(
    initial: Profile?,
    lastWeightKg: Double?,
    onSave: (Profile) -> Unit,
    onSaved: () -> Unit,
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(MfSpace.s4),
        verticalArrangement = Arrangement.spacedBy(MfSpace.s3),
    ) {
        Text("Профиль", style = MfText.titleLarge)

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
        if (error != null) {
            Text(error!!, style = MfText.bodySmall, color = Color(palette.bannerErrText))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s2)) {
            Button(onClick = {
                val profile = ProfileFormLogic.buildProfile(
                    sex = sex, birthDate = birthDate, heightCmText = heightCm,
                    activity = activity, goal = goal, deltaPctText = deltaPct,
                    initial = initial, nowMs = System.currentTimeMillis(),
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

/**
 * Чистая сборка [Profile] из полей формы (host-тестируется без Compose).
 * Не-формовые поля (bodyFatPct/bfSource/formula/stride/targetKcalOverride)
 * сохраняются из [initial] AS IS, чтобы редакторы M3/M5 не затирались формой M3.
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
            updatedAt = nowMs,
        )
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
