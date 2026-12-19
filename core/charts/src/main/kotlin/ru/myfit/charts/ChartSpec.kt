package ru.myfit.charts

/**
 * Модели спецификаций графика (CHARTS-DESIGN §2). Чистый Kotlin: ни одного
 * импорта Android/Compose (C-2) — ядро тестируется на хост-JVM (§9).
 */

/** Точка суточного ряда. value == null — дыра (данных нет), НЕ ноль (C-4). */
data class ChartPoint(val day: String, val value: Double?)

/** Стиль серии; маппинг в Color — только через ChartPalette (Compose-слой). */
enum class SeriesStyle { PRIMARY, STEPS_ACCENT, OUTLINE, DIM, PROTEIN, FAT, CARBS, WARN }

enum class ChartKind { LINE, BAR, STACKED_BAR, RING }

/**
 * Серия ряда. Конвенция ролей для смешанных графиков (заморожено волной 1,
 * CHARTS-DESIGN §5.2): при kind == BAR серией-столбцами является ПЕРВАЯ
 * серия спецификации, остальные рисуются линиями (MA7, ступень нормы);
 * при kind == STACKED_BAR столбцами-стеками являются серии с ненулевым
 * [stackGroup], остальные — линии (например суммарная длительность сна).
 */
data class ChartSeries(
    val id: String,
    val label: String,                    // подпись легенды («факт», «MA7», «глубокий»)
    val points: List<ChartPoint>,
    val style: SeriesStyle,
    val dashed: Boolean = false,          // EMA/ghost — пунктир [8f, 6f] (WeightScreen-манера)
    val bar: Boolean = false,             // BAR-режим: явная серия-столбец (иначе — первая)
    val showDots: Boolean = false,        // точки r=3dp на линии (вес)
    val stackGroup: String? = null,       // ключ стек-группы для STACKED_BAR (стадии сна)
)

/** Warn-аннотация (день + необязательная подпись; день из [ChartPoint.day]). */
data class PointMarker(val day: String, val label: String?)

/**
 * Элемент текстовой легенды (доступность: линии различимы и текстом, §8.7).
 * [seriesId] — привязка к серии (правка владельца 19.12 «привязывай к
 * легенде»); специальное значение "goal" — строка горизонтали цели.
 */
data class LegendEntry(
    val label: String,
    val style: SeriesStyle,
    val dashed: Boolean,
    val seriesId: String = "",
)

/**
 * Полная спецификация одного графика. Окно [fromDay..toDay] включительно,
 * ключи дней 'YYYY-MM-DD'. Пустое состояние (< 3 точек с значением, §3.5)
 * рисует экран-хозяин по [emptyText], не MfChart.
 */
data class ChartSpec(
    val kind: ChartKind,
    val series: List<ChartSeries>,
    val fromDay: String,                  // окно показа включительно ('YYYY-MM-DD')
    val toDay: String,
    val goalValue: Double? = null,        // горизонталь цели (шаги 8000, вес)
    val goalLabel: String = "цель",
    val stepLine: Boolean = false,        // ступенчатая линия нормы (ккал-норма по дням)
    val markers: List<PointMarker> = emptyList(),
    val legend: List<LegendEntry> = emptyList(),
    val emptyText: String,                // русское пустое состояние (всегда непустая строка)
    val semanticsLabel: String,           // contentDescription («График шагов»)
) {
    /**
     * Спецификация с выключенными тумблерами легенды сериями (правка 19.12):
     * скрытые id убирают серии; "goal" в hidden снимает горизонталь цели;
     * легенда фильтруется по тем же id.
     */
    fun withoutHidden(hidden: Set<String>): ChartSpec {
        if (hidden.isEmpty()) return this
        val hideGoal = "goal" in hidden
        return copy(
            series = series.filter { it.id !in hidden },
            goalValue = if (hideGoal) null else goalValue,
            legend = legend.filter { it.seriesId !in hidden },
        )
    }
}
