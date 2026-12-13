package ru.myfit.model

/**
 * Палитры дизайна-системы myfit (порт-шаблон MaPalette/MyAssist: семантические
 * роли, три режима). Цвета — ARGB Int (чистый Kotlin без Compose: палитры живут
 * в :core:model, маппинг в Material3-роли — в :core:ui, ТЗ §3.1/§9).
 */

enum class ThemeMode { LIGHT, DARK, AMOLED }

data class MyFitPalette(
    val primary: Int,
    val onPrimary: Int,
    val secondary: Int,
    val onSecondary: Int,
    val background: Int,
    val onBackground: Int,
    val surface: Int,
    val onSurface: Int,
    val surfaceVariant: Int,
    val onSurfaceVariant: Int,
    val outline: Int,
    val error: Int,
    val onError: Int,
)

private const val GREEN = 0xFF2E7D32.toInt()
private const val GREEN_LIGHT = 0xFF66BB6A.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
private const val BLACK = 0xFF000000.toInt()
private const val GREY_50 = 0xFFFAFAFA.toInt()
private const val GREY_100 = 0xFFF1F3F4.toInt()
private const val GREY_600 = 0xFF5F6368.toInt()
private const val DARK_BG = 0xFF121212.toInt()
private const val DARK_SURFACE = 0xFF1E1E1E.toInt()
private const val DARK_SURFACE_VARIANT = 0xFF2A2A2A.toInt()
private const val AMBER = 0xFFB26A00.toInt()
private const val RED = 0xFFBA1A1A.toInt()

object MyFitPalettes {

    val Light = MyFitPalette(
        primary = GREEN,
        onPrimary = WHITE,
        secondary = AMBER,
        onSecondary = WHITE,
        background = GREY_50,
        onBackground = BLACK,
        surface = WHITE,
        onSurface = BLACK,
        surfaceVariant = GREY_100,
        onSurfaceVariant = GREY_600,
        outline = 0xFF79747E.toInt(),
        error = RED,
        onError = WHITE,
    )

    val Dark = MyFitPalette(
        primary = GREEN_LIGHT,
        onPrimary = BLACK,
        secondary = 0xFFFFB74D.toInt(),
        onSecondary = BLACK,
        background = DARK_BG,
        onBackground = WHITE,
        surface = DARK_SURFACE,
        onSurface = WHITE,
        surfaceVariant = DARK_SURFACE_VARIANT,
        onSurfaceVariant = 0xFFCAC4D0.toInt(),
        outline = 0xFF938F99.toInt(),
        error = 0xFFFFB4AB.toInt(),
        onError = BLACK,
    )

    /** AMOLED: фон — чистый чёрный (OLED-пиксели выключены, экономия батареи). */
    val Amoled = Dark.copy(
        background = BLACK,
        surface = 0xFF0D0D0D.toInt(),
        surfaceVariant = 0xFF1A1A1A.toInt(),
    )

    fun forMode(mode: ThemeMode): MyFitPalette = when (mode) {
        ThemeMode.LIGHT -> Light
        ThemeMode.DARK -> Dark
        ThemeMode.AMOLED -> Amoled
    }

    fun isDark(mode: ThemeMode): Boolean = mode != ThemeMode.LIGHT
}
