package ru.myfit.reports

import ru.myfit.model.DayBoundary
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Диапазон отчёта: ключи суток 'YYYY-MM-DD' (сутки 04:00, [DayBoundary] — тот же
 * замороженный порог, что всё приложение; §2.2).
 */
data class ReportRange(val fromDay: String, val toDay: String) {
    init {
        require(fromDay <= toDay) { "начало периода позже конца: $fromDay > $toDay" }
    }

    companion object {
        /** Пресет «Неделя»: [days] суток до сегодня-ключа включительно. */
        fun week(todayKey: String, days: Int = 7): ReportRange = ReportRange(
            LocalDate.parse(todayKey).minusDays((days - 1).toLong()).toString(), todayKey,
        )

        /** Пресет «Месяц»: 30 суток до сегодня-ключа включительно. */
        fun month(todayKey: String, days: Int = 30): ReportRange = ReportRange(
            LocalDate.parse(todayKey).minusDays((days - 1).toLong()).toString(), todayKey,
        )

        /** Сегодняшний ключ (сутки 04:00) для момента [nowMs]. */
        fun todayKey(
            nowMs: Long = System.currentTimeMillis(),
            zone: ZoneId = ZoneId.systemDefault(),
        ): String = DayBoundary.dayKeyString(
            LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone),
        )
    }
}

/**
 * Одна секция data-brief (§2.1): заголовок + готовый Markdown с числами,
 * отформатированными приложением. [prose] — генерировать ли под секцией
 * ИИ-анализ; [noData] — секция деградировала (§1.4/§7.3), прозу не просим.
 */
data class BriefSection(
    val id: String,
    val title: String,
    val dataLines: String,
    val prose: Boolean = false,
    val noData: Boolean = false,
)

/** Метаданные brief для шапки отчёта (§2.1). */
data class BriefMeta(
    val type: ReportTypeId,
    val fromDay: String,
    val toDay: String,
    val createdAtMs: Long,
    val sources: List<String>,
    // Имя владельца из profiles (правка 13.12: персонализация отчётов);
    // null/пустое — строка «Владелец» в шапке не печатается.
    val ownerName: String? = null,
)

/** Детерминированный data-brief: антигаллюцинационный контракт (R-1, §2.1). */
data class DataBrief(
    val meta: BriefMeta,
    val sections: List<BriefSection>,
)

/** Задание на генерацию (§2.5): тип + период + опциональный промпт custom_range. */
data class ReportSpec(
    val type: ReportTypeId,
    val range: ReportRange,
    val customPrompt: String? = null,
) {
    /** Обрезка пользовательского промпта по лимиту каталога (§1.7). */
    val customPromptCapped: String?
        get() = customPrompt?.trim()?.take(ReportCatalog.MAX_CUSTOM_PROMPT_CHARS)?.ifBlank { null }
}

/** Результат генерации (§2.5): канон — Markdown (R-7). */
data class GeneratedReport(
    val title: String,
    val md: String,
    val dryOnly: Boolean,
)

/** Строка для вставки в reports (save, §6.2). */
data class SavedReport(
    val type: String,
    val periodStart: String,
    val periodEnd: String,
    val createdAt: Long,
    val title: String,
    val dry: Boolean,
    val md: String,
)

/** Прочитанная строка reports целиком (get, §6.2). */
data class StoredReport(
    val id: Long,
    val type: String,
    val periodStart: String,
    val periodEnd: String,
    val createdAt: Long,
    val title: String,
    val dry: Boolean,
    val md: String,
)

/** Строка истории без md (history, §6.2). */
data class ReportSummary(
    val id: Long,
    val type: String,
    val periodStart: String,
    val periodEnd: String,
    val createdAt: Long,
    val title: String,
    val dry: Boolean,
)

/** Итог секции в стримере прогресса (ReportProgressScreen, §5.1). */
enum class SectionStatus { RUNNING, PROSE, DRY }

/** Событие прогресса одной секции для UI-стримера (§2, onSection). */
sealed interface SectionProgress {
    val sectionId: String

    data class Started(override val sectionId: String, val title: String) : SectionProgress

    /** Накопленный прозаический текст секции во время стрима. */
    data class Streaming(override val sectionId: String, val text: String) : SectionProgress

    data class Finished(
        override val sectionId: String,
        val title: String,
        val status: SectionStatus,
    ) : SectionProgress
}

/**
 * Русское форматирование чисел data-brief (§2.1: разделитель «,», группы по 3
 * через пробел, единицы «ккал», «кг», «шаг.»). Brief финален — UI ничего
 * переформатирует, NumberGuard сверяет прозу с этими же строками.
 */
object Fmt {

    /** Число с [dec] знаками после запятой: 1234.5 → «1 234,5». */
    fun num(v: Double, dec: Int = 0): String {
        if (v.isNaN() || v.isInfinite()) return "—"
        val neg = v < 0
        val scaled = abs(v)
        val factor = when (dec) {
            0 -> 1.0
            1 -> 10.0
            else -> Math.pow(10.0, dec.toDouble())
        }
        val scaledLong = (scaled * factor).roundToLong()
        val wholePart = if (dec == 0) scaledLong else scaledLong / factor.toLong()
        val sb = StringBuilder(grouped(wholePart))
        if (dec > 0) {
            val frac = (scaledLong - wholePart * factor.toLong()).toString().padStart(dec, '0')
            sb.append(',').append(frac)
        }
        return if (neg) "-$sb" else sb.toString()
    }

    /** Целое с группировкой: 8000 → «8 000». */
    fun int(v: Long): String = grouped(v)

    /** Дробное в кг: 79.3125 → «79,3». */
    fun kg(v: Double): String = "${num(v, 1)} кг"

    /** Калории: 2066.67 → «2 067 ккал». */
    fun kcal(v: Double): String = "${num(v)} ккал"

    /** Граммы БЖУ: 84.2 → «84 г». */
    fun grams(v: Double): String = "${num(v)} г"

    /** Шаги: 7532 → «7 532 шаг.» */
    fun steps(v: Long): String = "${grouped(v)} шаг."

    /** Километры из метров: 4123.0 → «4,1 км». */
    fun kmFromMeters(m: Double): String = "${num(m / 1000.0, 1)} км"

    /** Доля в процентах: (30, 120) → «25 %». */
    fun percent(part: Double, total: Double): String =
        if (total <= 0.0) "—" else "${num(part / total * 100.0)} %"

    private fun grouped(v: Long): String {
        val neg = v < 0
        val s = abs(v).toString()
        val sb = StringBuilder()
        for ((i, ch) in s.withIndex()) {
            if (i > 0 && (s.length - i) % 3 == 0) sb.append(' ')
            sb.append(ch)
        }
        return if (neg) "-$sb" else sb.toString()
    }
}

/** Дата/время сборки в шапке (§2 «дата сборки»). */
internal fun formatStamp(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), zone)
        .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
