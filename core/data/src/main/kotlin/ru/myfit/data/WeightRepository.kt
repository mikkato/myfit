package ru.myfit.data

import ru.myfit.model.DayBoundary
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Запись вес-журнала (weight_log, ТЗ §4.7). `source` — ключ CHECK-схемы
 * ('manual'|'hc'|'zip'); для ручного ввода репозитория всегда 'manual'.
 */
data class WeightEntry(
    val id: Long,
    val day: String,
    val weightKg: Double,
    val source: String,
    val createdAt: Long,
)

/**
 * Вес-журнал (weight_log, ТЗ §4.7, A-M4): ручной ввод ('manual'), последний
 * замер, диапазон по created_at и удаление записи. Ключ дня — сутки 04:00
 * ([DayBoundary], тот же замороженный порог, что DayKeys в :core:health:
 * data не зависит от health, а правило одно на всё приложение).
 *
 * upsert по UNIQUE(day, source): повторное взвешивание в те же сутки
 * заменяет значение (одна ручная точка на день — инвариант EMA-тренда).
 * Диапазон 20..400 кг = CHECK схемы V01 (схема финальна, не расширяем);
 * UI-диалог принимает ввод 0,1..300 и показывает русскую ошибку до записи.
 */
class WeightRepository(private val gateway: SqlGateway) {

    /** Ручная запись веса на сутки [nowMs] (ключ дня — [zone], порог 04:00). */
    fun insert(
        weightKg: Double,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        day: String? = null,
    ): Long {
        require(weightKg >= INPUT_MIN_KG && weightKg <= INPUT_MAX_KG) {
            "вес вне диапазона ${INPUT_MIN_KG}–${INPUT_MAX_KG} кг: $weightKg"
        }
        require(weightKg in SCHEMA_MIN_KG..SCHEMA_MAX_KG) {
            "вес вне диапазона схемы ${SCHEMA_MIN_KG.toInt()}–${SCHEMA_MAX_KG.toInt()} кг: $weightKg"
        }
        // М4.7: day — явный день обзора (прошлый рацион); null — сутки от nowMs.
        val dayKey = day ?: DayBoundary.dayKeyString(
            LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone),
        )
        gateway.exec(
            """
            INSERT INTO weight_log (day, weight_kg, source, created_at)
            VALUES (?, ?, 'manual', ?)
            ON CONFLICT(day, source) DO UPDATE SET
                weight_kg = excluded.weight_kg,
                created_at = excluded.created_at
            """.trimIndent(),
            listOf(dayKey, weightKg, nowMs),
        )
        return idOf(dayKey, "manual") ?: 0L
    }

    /** Последний замер (по дню, затем id); null — взвешиваний не было. */
    fun latest(): WeightEntry? =
        rowToEntry(
            gateway.query(
                "SELECT id, day, weight_kg, source, created_at FROM weight_log " +
                    "ORDER BY day DESC, id DESC LIMIT 1",
            ).firstOrNull(),
        )

    /** Записи с created_at ∈ [fromMs, toMs] по возрастанию момента. */
    fun range(fromMs: Long, toMs: Long): List<WeightEntry> =
        gateway.query(
            "SELECT id, day, weight_kg, source, created_at FROM weight_log " +
                "WHERE created_at >= ? AND created_at <= ? ORDER BY created_at ASC, id ASC",
            listOf(fromMs, toMs),
        ).mapNotNull(::rowToEntry)

    /** Все записи (EMA строится по полной истории — окна лишь для показа). */
    fun all(): List<WeightEntry> =
        gateway.query(
            "SELECT id, day, weight_kg, source, created_at FROM weight_log " +
                "ORDER BY created_at ASC, id ASC",
        ).mapNotNull(::rowToEntry)

    /**
     * Целевой вес (profiles.goal_weight_kg, ТЗ §4.8 v1.1) для линии цели и
     * плато-баннера; null — цель не задана. Только чтение: анкету v1.2 и
     * запись колонки не трогаем (ProfileRepository.save её сохраняет AS IS).
     */
    fun goalWeightKg(): Double? =
        (gateway.query("SELECT goal_weight_kg FROM profiles WHERE id = 1")
            .firstOrNull()?.firstOrNull() as? Number)?.toDouble()

    /** Удаление записи по id (крестик в списке замеров оверлея «Вес»). */
    fun delete(id: Long) {
        gateway.exec("DELETE FROM weight_log WHERE id = ?", listOf(id))
    }

    private fun idOf(day: String, source: String): Long? =
        (gateway.query(
            "SELECT id FROM weight_log WHERE day = ? AND source = ?",
            listOf(day, source),
        ).firstOrNull()?.firstOrNull() as? Number)?.toLong()

    private fun rowToEntry(row: List<Any?>?): WeightEntry? = row?.let {
        WeightEntry(
            id = (it[0] as Number).toLong(),
            day = it[1] as String,
            weightKg = (it[2] as Number).toDouble(),
            source = it[3] as String,
            createdAt = (it[4] as Number).toLong(),
        )
    }

    companion object {
        /** Ввод диалога «Взвеситься» (ТЗ A-M4): 0,1..300 кг. */
        const val INPUT_MIN_KG = 0.1
        const val INPUT_MAX_KG = 300.0

        /** CHECK(weight_log.weight_kg) схемы V01 — жёстче диапазона диалога. */
        const val SCHEMA_MIN_KG = 20.0
        const val SCHEMA_MAX_KG = 400.0
    }
}
