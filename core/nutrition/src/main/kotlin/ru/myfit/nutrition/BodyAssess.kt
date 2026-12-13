package ru.myfit.nutrition

import ru.myfit.model.Sex
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * Локальная оценка состава тела (ТЗ §3.3/§5.5, v1.1 усечена: без фото-оценок):
 *  — % жира по окружностям US Navy (ручной ввод neck/waist/hip, формулы и
 *    константы — дословно из ТЗ §3.3, clamp результата 3..70 %);
 *  — EMA-7 тренд дневного веса из weight_log (ТЗ §9.1 «EMA-7 тренд»);
 *  — детектор плато: 14 дней, |Δ| < 5 % (баннер «14 дней без движения (±5 %)»,
 *    ТЗ §9.1/§9.2 v1.1 A-M4);
 *  — класс ИМТ (шкала under|normal|over|obese — ТЗ §5.5, пороги ВОЗ 18.5/25/30).
 * Чистый Kotlin; весовая часть — через SqlGateway (М1-паттерн DiaryRepository).
 */

/** Класс ИМТ (enum-значения схемы assess_json и UI-классы ТЗ §5.5). */
enum class BmiClass(val dbKey: String) {
    UNDER("under"),
    NORMAL("normal"),
    OVER("over"),
    OBESE("obese"),
    ;

    companion object {
        fun fromKey(key: String): BmiClass? = entries.firstOrNull { it.dbKey == key }
    }
}

object BodyAssess {

    /** Замороженный clamp результата US Navy (ТЗ: правдоподобный диапазон % жира). */
    const val BF_MIN = 3.0
    const val BF_MAX = 70.0

    /**
     * % жира US Navy (метод окружностей, константы — дословно ТЗ §3.3, см; log10):
     * ♂ `495/(1.0324 − 0.19077·log10(живот−шея) + 0.15456·log10(рост)) − 450`
     * ♀ `495/(1.29579 − 0.35004·log10(живот+бедро−шея) + 0.221·log10(рост)) − 450`
     * Результат clamp'ится в 3..70. Требует waist > neck (иначе аргумент log10
     * ≤ 0 и формула неопределима) → null. hipCm обязателен только для ♀.
     */
    fun usNavyBodyFatPct(
        sex: Sex,
        heightCm: Double,
        neckCm: Double,
        waistCm: Double,
        hipCm: Double?,
    ): Double? {
        val v = when (sex) {
            Sex.MALE -> {
                if (waistCm <= neckCm || heightCm <= 0) return null
                495.0 / (1.0324 - 0.19077 * log10(waistCm - neckCm) +
                    0.15456 * log10(heightCm)) - 450.0
            }
            Sex.FEMALE -> {
                if (hipCm == null || waistCm + hipCm <= neckCm || heightCm <= 0) return null
                495.0 / (1.29579 - 0.35004 * log10(waistCm + hipCm - neckCm) +
                    0.221 * log10(heightCm)) - 450.0
            }
        }
        if (v.isNaN() || v.isInfinite()) return null
        return v.coerceIn(BF_MIN, BF_MAX)
    }

    /** ИМТ = вес / рост² (м). */
    fun bmi(weightKg: Double, heightCm: Double): Double =
        weightKg / ((heightCm / 100.0) * (heightCm / 100.0))

    /**
     * Класс ИМТ по порогам ВОЗ (границы belong верхнему классу: 18.5→normal,
     * 25→over, 30→obese — «ниже 18.5»/«не ниже 25»/«не ниже 30»).
     */
    fun bmiClass(weightKg: Double, heightCm: Double): BmiClass {
        val i = bmi(weightKg, heightCm)
        return when {
            i < 18.5 -> BmiClass.UNDER
            i < 25.0 -> BmiClass.NORMAL
            i < 30.0 -> BmiClass.OVER
            else -> BmiClass.OBESE
        }
    }

    /**
     * EMA дневного веса с α = 2/(n+1), n = 7 (стандартный EMA-7; α заморожена
     * как 0.25). Идём по дням возрастая; первая точка = первое наблюдение.
     * input пуст → null.
     */
    fun ema7(weightsByDayAsc: List<Double>): Double? {
        if (weightsByDayAsc.isEmpty()) return null
        val alpha = 2.0 / (7.0 + 1.0)
        var ema = weightsByDayAsc.first()
        for (w in weightsByDayAsc.drop(1)) ema += alpha * (w - ema)
        return ema
    }

    /**
     * Детектор плато веса (ТЗ §9.2: «14 дней без движения (±5 %)»): по ряду
     * EMA-7 тренда за последние [windowDays]+1 наблюдений (включая самое
     * стартое как базу) |Δ| < 5 % от базового → true. Ряд короче окна → false
     * (о плато судить рано). Ряд — значения EMA на день, по возрастанию дат.
     */
    fun isPlateau(emaTrendAsc: List<Double>, windowDays: Int = 14, relEps: Double = 0.05): Boolean {
        if (emaTrendAsc.size < windowDays + 1) return false
        val window = emaTrendAsc.takeLast(windowDays + 1)
        val base = window.first()
        if (base <= 0) return false
        return window.all { abs(it - base) / base < relEps }
    }

    /**
     * Одна точка ряда веса (для плато-детектора). День 'YYYY-MM-DD' + вес.
     * Дубли дней (разные source в weight_log) схлопываются средним — EMA
     * определён на один вес на день.
     */
    data class WeightPoint(val day: String, val weightKg: Double)

    /** Ряд: схлопнуть дубли по дню (среднее), отсортировать по дню возр. */
    fun collapseByDay(points: List<WeightPoint>): List<WeightPoint> =
        points.groupBy { it.day }
            .map { (day, ps) -> WeightPoint(day, ps.sumOf { it.weightKg } / ps.size) }
            .sortedBy { it.day }

    /**
     * EMA-7 тренд веса из weight_log поверх SqlGateway (ТЗ §4.7; rows — все
     * source; дубли дней — среднее). Возвращает ряд EMA на каждый день
     * (по возрастанию дат) — готовый вход [isPlateau] и графика.
     */
    fun emaTrendFromWeightLog(gateway: SqlGateway): List<Double> {
        val rows = gateway.query(
            "SELECT day, weight_kg FROM weight_log ORDER BY day ASC",
        )
        val collapsed = collapseByDay(
            rows.map { WeightPoint(it[0] as String, (it[1] as Number).toDouble()) },
        )
        if (collapsed.isEmpty()) return emptyList()
        val alpha = 2.0 / (7.0 + 1.0)
        val out = ArrayList<Double>(collapsed.size)
        var ema = collapsed.first().weightKg
        out += ema
        for (p in collapsed.drop(1)) {
            ema += alpha * (p.weightKg - ema)
            out += ema
        }
        return out
    }

    /**
     * Плато по weight_log одним вызовом: EMA-ряд + окно 14 дней, Δ<5 % (ТЗ §9.1
     * A-M4). <windowDays+1 наблюдений — false.
     */
    fun isPlateauFromWeightLog(gateway: SqlGateway, windowDays: Int = 14): Boolean =
        isPlateau(emaTrendFromWeightLog(gateway), windowDays)

    /** Округление до 0.1 (для отображения BF%/веса — как в Norms). */
    fun round1(v: Double): Double = (v * 10).roundToInt() / 10.0
}
