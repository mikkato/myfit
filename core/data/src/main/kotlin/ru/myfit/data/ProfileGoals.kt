package ru.myfit.data

/**
 * Хранение пользовательских целей рациона/затрат (Поправки v1.3 §B-1):
 * SettingsKv-ключи без миграции профилей и без правки save()/Profile-маппинга.
 * Целевой вес хранится НЕ здесь — в колонке profiles.goal_weight_kg
 * ([ProfileRepository.updateGoalWeight], колонка есть в V01).
 *
 * Двойник-абстракция [GoalsKv] — паттерн `SyncKv` (:core:sync не тянет
 * Android-классы; здесь наоборот — ProfileGoals в :core:data рядом с
 * SettingsKv, а host-тесты гоняют Map-фейк через интерфейс).
 */
interface GoalsKv {
    fun getString(key: String): String?

    /** null — удалить значение (цель снята). */
    fun putString(key: String, value: String?)
}

/** Адаптер боевого [SettingsKv] (SP `mf_settings`) к [GoalsKv]. */
fun SettingsKv.asGoalsKv(): GoalsKv = object : GoalsKv {
    override fun getString(key: String): String? = this@asGoalsKv.getString(key, null)
    override fun putString(key: String, value: String?) {
        if (value == null) this@asGoalsKv.remove(key) else this@asGoalsKv.putString(key, value)
    }
}

/**
 * Целевая калорийность рациона и целевые затраты энергии (обе nullable):
 * отсутствие ключа = цель не задана (расчёты идут по локальной рекомендации).
 * Значения — целые ккал, сериализация строкой (null → ключ удаляется).
 */
class ProfileGoals(private val kv: GoalsKv) {

    /** Целевая ккал/сут; null — цель не задана / значение битое. */
    fun targetKcal(): Int? = decodeKcal(kv.getString(KEY_GOAL_KCAL))

    /** Целевые затраты ккал/сут; null — цель не задана / значение битое. */
    fun targetBurnKcal(): Int? = decodeKcal(kv.getString(KEY_GOAL_BURN_KCAL))

    fun setTargetKcal(value: Int?) = kv.putString(KEY_GOAL_KCAL, encodeKcal(value))

    fun setTargetBurnKcal(value: Int?) = kv.putString(KEY_GOAL_BURN_KCAL, encodeKcal(value))

    companion object {
        /** Ключи SP (Поправки v1.3 §B-1; пересечения с существующими нет). */
        const val KEY_GOAL_KCAL = "goal_kcal_override_kcal"
        const val KEY_GOAL_BURN_KCAL = "goal_burn_override_kcal"

        fun encodeKcal(value: Int?): String? = value?.toString()

        /** Битое/пустое значение → null (цель считается несёт — UI разберёт ввод). */
        fun decodeKcal(raw: String?): Int? = raw?.trim()?.takeIf { it.isNotEmpty() }?.toIntOrNull()
    }
}
