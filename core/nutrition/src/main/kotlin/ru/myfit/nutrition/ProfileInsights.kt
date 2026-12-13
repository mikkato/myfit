package ru.myfit.nutrition

import ru.myfit.model.Norms
import ru.myfit.model.Profile

/**
 * Компактная русская сводка профиля+анкеты для LLM (ТЗ §4.8 v1.2/§7.3).
 *
 * TODO(M5): подается в myfit_profile_get — ассистент включает сводку в
 * анкерные данные tool-ответа (TZ §7.3), оценка через LLM точного
 * профилирования.
 *
 * Правила (зеркало теста ProfileInsightsTest): строка всегда содержит базу
 * (пол/возраст/рост/вес/КФА/цель ккал при наличии [norms]); анкетные строки
 * добавляются ТОЛЬКО для заполненных полей; пустая анкета → одна базовая
 * строка без слова «null» и без пустых сегментов.
 */
object ProfileInsights {

    /**
     * @param lastWeightKg последний вес из weight_log (null — «вес не записан»)
     * @param norms нормы на сегодня (null — ещё не посчитаны)
     */
    fun summaryForLlm(profile: Profile, lastWeightKg: Double?, norms: Norms?): String {
        val parts = mutableListOf<String>()
        val sexRu = if (profile.sex == ru.myfit.model.Sex.FEMALE) "женщина" else "мужчина"
        parts += "$sexRu, рост ${fmt(profile.heightCm)} см"
        parts += if (lastWeightKg != null) "вес ${fmt(lastWeightKg)} кг" else "вес не записан"
        parts += "активность ×${profile.activity.factor}"
        if (norms != null) {
            parts += "норма ${norms.targetKcal.toInt()} ккал " +
                "(Б ${norms.proteinG.toInt()}/Ж ${norms.fatG.toInt()}/У ${norms.carbG.toInt()})"
        }
        // ── Анкета (v1.2): только заполненные поля ────────────────────────────
        profile.activityType?.let { parts += "тип активности: ${it.labelRu.lowercase()}" }
        profile.typicalMeals?.takeIf { it.isNotEmpty() }?.let {
            parts += "типичные блюда: ${it.joinToString(", ")}"
        }
        profile.mealFreq?.let { parts += "приёмов пищи $it" }
        profile.snackHabit?.let { parts += "перекусы: ${it.labelRu.lowercase()}" }
        profile.waterCups?.let { parts += "вода $it стаканов" }
        profile.sleepHours?.let { parts += "сон $it ч" }
        profile.alcohol?.let { parts += "алкоголь ${it.labelRu.lowercase()}" }
        profile.smoking?.let { parts += "курение: ${it.labelRu.lowercase()}" }
        profile.dietStyle?.let { parts += "стиль: ${it.labelRu.lowercase()}" }
        profile.foodDislikes?.takeIf { it.isNotBlank() }?.let {
            parts += "нелюбимые: ${splitCsv(it).joinToString(", ")}"
        }
        profile.cookingStyle?.let { parts += "готовка: ${it.labelRu.lowercase()}" }
        return parts.joinToString("; ")
    }

    /** CSV «а, б,в» → чистые токены (тот же канон, что food_dislikes в форме). */
    fun splitCsv(raw: String): List<String> =
        raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** 182.0 → «182»; 182.5 → «182,5» (русская десятичная запятая в сводке). */
    private fun fmt(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString()
        else v.toString().replace('.', ',')
}
