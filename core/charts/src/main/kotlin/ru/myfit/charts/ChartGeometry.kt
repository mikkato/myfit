package ru.myfit.charts

/**
 * Геометрия ряда -> пиксели (CHARTS-DESIGN §1/§8): слоты, бары, стек,
 * hit-test. Чистый Kotlin (Float — пиксели), ноль Android/Compose — ядро
 * тестируется на хост-JVM (§9). Координаты: x вправо, y вниз, (0,0) — левый
 * верх области графика.
 *
 * Конвенция слоёв x: все серии одного ChartSpec плотные по одним и тем же
 * дням (ряд строится TrendMath.binByDay, на чипе 365 — weeklyAggregate),
 * поэтому слот i одной серии = слот i другой; x(i) — формула WeightScreen:188
 * (`width * i / (n - 1)`, одиночный слот — центр).
 */

/** Прямоугольник в пикселях (x, y — левый верх). */
data class RectF(val x: Float, val y: Float, val w: Float, val h: Float)

/** Сегмент стека в значениях ряда (не в пикселях — пикселит вызывающий слой). */
data class StackSegment(val index: Int, val from: Double, val to: Double, val hatched: Boolean)

class ChartGeometry(
    val slotCount: Int,
    val widthPx: Float,
    val heightPx: Float,
    /** Отступ рисования от кромок (правка 19.12, D4): крайние бары целиком в холсте. */
    val insetPx: Float = 0f,
) {
    private val drawWidth: Float = (widthPx - 2f * insetPx).coerceAtLeast(1f)

    /** Шаг между центрами соседних слотов (формула WeightScreen:188, в inset-рамке). */
    val slotWidth: Float = if (slotCount > 1) drawWidth / (slotCount - 1) else drawWidth

    /** Центр слота i (x). */
    fun slotX(index: Int): Float = when {
        slotCount <= 1 -> widthPx / 2f
        else -> insetPx + drawWidth * index / (slotCount - 1)
    }

    /** Доля по высоте -> y в пикселях (0 = низ, 1 = верх; зеркало fraction). */
    fun yOfFraction(fraction: Float): Float = ((1f - fraction.coerceIn(0f, 1f)) * heightPx)

    /**
     * Ширина бара под [barsPerSlot] серий в одном слоте (стек/группы), с
     * зазором [gapPx] между соседними барами слота.
     */
    fun barWidthPx(barsPerSlot: Int = 1, gapPx: Float = 2f): Float {
        val per = if (slotCount > 1) slotWidth else widthPx
        val w = (per - gapPx * (barsPerSlot + 1)) / barsPerSlot.coerceAtLeast(1)
        return w.coerceAtLeast(1f)
    }

    /**
     * Прямоугольник бара: слот [index] (центр — slotX со сдвигом под
     * [barOrdinal]-й бар группы из [barsPerSlot]), верх [topPx] (уже в
     * пикселях), низ — базовая линия (heightPx). Нулевой/пустой слот не
     * сдвигает соседей — позиция зависит только от индекса слота.
     */
    fun barRect(
        index: Int,
        topPx: Float,
        barWidthPx: Float,
        barOrdinal: Int = 0,
        barsPerSlot: Int = 1,
        gapPx: Float = 2f,
    ): RectF {
        val groupCenterShift = (barOrdinal - (barsPerSlot - 1) / 2f) * (barWidthPx + gapPx)
        val x = slotX(index) + groupCenterShift - barWidthPx / 2f
        val top = topPx.coerceIn(0f, heightPx)
        return RectF(x, top, barWidthPx, (heightPx - top).coerceAtLeast(0f))
    }

    /**
     * Hit-test: индекс ближайшего слота по x (бинарный поиск по возрастанию
     * slotX). Тап левее первого / правее последнего слота — ближайший крайний
     * (контракт §5.5 «ближайший бин»). slotCount <= 0 -> -1.
     */
    fun hitIndex(xPx: Float): Int {
        if (slotCount <= 0) return -1
        if (slotCount == 1) return 0
        var lo = 0
        var hi = slotCount - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (slotX(mid) <= xPx) lo = mid else hi = mid
        }
        return if (kotlin.math.abs(slotX(lo) - xPx) <= kotlin.math.abs(slotX(hi) - xPx)) lo else hi
    }

    companion object {

        /**
         * Стек-раскладка снизу вверх в значениях ряда (§3): непустые стадии
         * складываются подряд от 0; NULL-стадия при известном итоговом
         * [totalOverride] — штрихованный сегмент-заготовка (не пустое место);
         * все стадии null при известном итоговом — один штрихованный блок
         * «стадии недоступны» (UX P0.4).
         */
        fun stackLayout(values: List<Double?>, totalOverride: Double? = null): List<StackSegment> {
            val out = ArrayList<StackSegment>()
            var cursor = 0.0
            for ((i, v) in values.withIndex()) {
                if (v != null) {
                    out += StackSegment(i, cursor, cursor + v, hatched = false)
                    cursor += v
                }
            }
            if (totalOverride != null && totalOverride > cursor) {
                // Хвост без известных стадий — штриховка-заготовка; если все
                // стадии null, это и есть единственный блок [0..total].
                out += StackSegment(index = values.indices.lastOrNull() ?: 0, from = cursor, to = totalOverride, hatched = true)
            }
            return out
        }
    }
}
