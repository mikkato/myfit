package ru.myfit.charts

/**
 * Ось Y (CHARTS-DESIGN §3): min/max по всем значениям+цели,
 * pad = max((max-min)*0.08, minPad); minPad: 0.5 для веса (WeightScreen:184),
 * 0.0 иначе; для столбцов min принудительно 0 (верх pad'ится). Формула
 * дословно WeightScreen.kt:178-189 — parity-золото (§9, ChartScaleTest).
 */
data class ChartYScale(val min: Double, val max: Double) {

    /** Доля значения по высоте: 0 = низ, 1 = верх (подпись цели вне Canvas). */
    fun fraction(value: Double): Float {
        val span = max - min
        return if (span <= 0.0) 0.5f
        else ((value - min) / span).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        /**
         * [barMode] = true — столбцы/стек: min принудительно 0, pad только
         * сверху (§3). Иначе — симметричный pad по формуле WeightScreen.
         */
        fun of(values: Collection<Double>, goal: Double? = null, minPad: Double = 0.0): ChartYScale =
            of(values, goal, minPad, barMode = false)

        fun of(
            values: Collection<Double>,
            goal: Double?,
            minPad: Double,
            barMode: Boolean,
        ): ChartYScale {
            val all = ArrayList(values)
            if (goal != null) all += goal
            if (all.isEmpty()) return ChartYScale(0.0, 1.0)
            var minV = all.min()
            var maxV = all.max()
            if (barMode) {
                // Столбцы: база 0 обязательна; pad'им только верх (минус pad
                // снизу отбросил бы основания столбцов за холст).
                minV = minOf(minV, 0.0)
                val pad = ((maxV - minV) * 0.08).coerceAtLeast(minPad)
                return ChartYScale(minV, maxV + pad)
            }
            val pad = ((maxV - minV) * 0.08).coerceAtLeast(minPad)
            minV -= pad
            maxV += pad
            return ChartYScale(minV, maxV)
        }
    }
}
