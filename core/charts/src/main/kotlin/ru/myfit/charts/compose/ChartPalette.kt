package ru.myfit.charts.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import ru.myfit.charts.SeriesStyle
import ru.myfit.ui.LocalMfPalette

/**
 * Палитра графика: SeriesStyle -> Color + служебные цвета (CHARTS-DESIGN §2).
 * Строится ТОЛЬКО из LocalMfPalette (Int -> Color), литералы запрещены
 * (UI-DOC §6.2 п.1). [dim] — приглушённое «сырьё» C-5: onSurfaceVariant 60 %.
 */
@Immutable
data class ChartPalette(
    val primary: Color,
    val stepsAccent: Color,
    val outline: Color,
    val grid: Color,
    val dim: Color,
    val warnBg: Color,
    val warnText: Color,
    val protein: Color,
    val fat: Color,
    val carbs: Color,
    val emptyText: Color,
    val surface: Color,
) {
    companion object {
        /** Читает LocalMfPalette.current; роли -> Int -> Color (без литералов). */
        @Composable
        fun remember(): ChartPalette {
            val p = LocalMfPalette.current
            // fully-qualified: имя компаньона затеняет top-level remember
            return androidx.compose.runtime.remember(p) {
                ChartPalette(
                    primary = Color(p.primary),
                    stepsAccent = Color(p.stepsAccent),
                    outline = Color(p.outline),
                    grid = Color(p.outlineVariant),
                    dim = Color(p.onSurfaceVariant).copy(alpha = 0.6f),
                    warnBg = Color(p.bannerWarnBg),
                    warnText = Color(p.bannerWarnText),
                    protein = Color(p.protein),
                    fat = Color(p.fat),
                    carbs = Color(p.carbs),
                    emptyText = Color(p.onSurfaceVariant),
                    surface = Color(p.surface),
                )
            }
        }
    }

    /** Маппинг enumerated, без веток в рендере (§2). */
    fun color(style: SeriesStyle): Color = when (style) {
        SeriesStyle.PRIMARY -> primary
        SeriesStyle.STEPS_ACCENT -> stepsAccent
        SeriesStyle.OUTLINE -> outline
        SeriesStyle.DIM -> dim
        SeriesStyle.PROTEIN -> protein
        SeriesStyle.FAT -> fat
        SeriesStyle.CARBS -> carbs
        SeriesStyle.WARN -> warnText
    }

    /** ARGB-роль для ChartCanvas (Int-домены MyFitPalette). */
    fun argb(style: SeriesStyle): Int = color(style).toArgb()

    /** Сетка/базовая линия (outlineVariant). */
    val gridArgb: Int get() = grid.toArgb()

    /** Риса «нет данных» в пустом слоте: grid с alpha (дыра != 0, C-4). */
    val holeArgb: Int get() = grid.copy(alpha = 0.8f).toArgb()
}
