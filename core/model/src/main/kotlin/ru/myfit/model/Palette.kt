package ru.myfit.model

/**
 * Палитры дизайн-системы myfit — дословный перенос hex-таблицы UI-DOC §1.1
 * (FROZEN v1.1). Одно поле = один токен §1.1; цвета — ARGB Int (чистый Kotlin
 * без Compose: палитры живут в :core:model, маппинг в Material3-роли и
 * CompositionLocal — в :core:ui, UI-DOC §6.1/§6.2).
 *
 * Литералы `Color(0xFF...)` вне этих трёх палитр запрещены (UI-DOC §6.2 п.1).
 * Контрасты текстовых пар зафиксированы тестом PaletteContrastTest (WCAG).
 */

/** Режим темы (UI-DOC §1.1): Системная разрешается в :core:ui → LIGHT/DARK. */
enum class ThemeMode { LIGHT, DARK, AMOLED }

@Suppress("LongParameterList")
data class MyFitPalette(
    // ── поверхности (иерархия тонами, UI-DOC §1.5: тени нет) ────────────────
    val background: Int,
    val surface: Int,
    val surfaceContainerLowest: Int,
    val surfaceContainerLow: Int,
    val surfaceContainer: Int,
    val surfaceContainerHigh: Int,
    val surfaceContainerHighest: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val outline: Int,
    val outlineVariant: Int,
    // ── первичная/вторичная ──────────────────────────────────────────────────
    val primary: Int,
    val onPrimary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int,
    val secondary: Int,
    val onSecondary: Int,
    val secondaryContainer: Int,
    val onSecondaryContainer: Int,
    // ── калорийные состояния (кольцо, чипы) ─────────────────────────────────
    val kcalGood: Int,
    val goodContainer: Int,
    val onGoodContainer: Int,
    val kcalWarning: Int,
    val warnContainer: Int,
    val onWarnContainer: Int,
    val kcalOver: Int,
    val overContainer: Int,
    val onOverContainer: Int,
    // ── триада макросов (FD-4: Б-синий / Ж-янтарь / У-фиолетовый) ───────────
    val protein: Int,
    val proteinContainer: Int,
    val onProteinContainer: Int,
    val fat: Int,
    val fatContainer: Int,
    val onFatContainer: Int,
    val carbs: Int,
    val carbsContainer: Int,
    val onCarbsContainer: Int,
    val stepsAccent: Int,
    val stepsContainer: Int,
    val onStepsContainer: Int,
    // ── источники данных (UI-DOC §2.6; подписи: hc/sensor/zip/manual,
    //    для товаров: OFF/ВВ/дамп/мой) ───────────────────────────────────────
    val srcHc: Int,
    val srcHcContainer: Int,
    val onSrcHcContainer: Int,
    val srcSensor: Int,
    val srcSensorContainer: Int,
    val onSrcSensorContainer: Int,
    val srcZip: Int,
    val srcZipContainer: Int,
    val onSrcZipContainer: Int,
    val srcManual: Int,
    val srcManualContainer: Int,
    val onSrcManualContainer: Int,
    // ── служебные ────────────────────────────────────────────────────────────
    val ringTrack: Int,
    val scrim: Int,
    val snackbarBg: Int,
    val snackbarText: Int,
    val snackbarAction: Int,
    val bannerWarnBg: Int,
    val bannerWarnText: Int,
    val bannerErrBg: Int,
    val bannerErrText: Int,
    val link: Int,
)

private const val OPAQUE = 0xFF000000L

private fun rgb(hex: Int): Int = (OPAQUE or hex.toLong()).toInt()

object MyFitPalettes {

    /** LIGHT — UI-DOC §1.1 (правка аудита 13.12: фон #F6F7F9 → #EDF0F4,
     *  чтобы полупрозрачное стекло §1.8 читалось тоновым разрывом; контраст
     *  onSurface к фону остаётся > 13:1). */
    val Light = MyFitPalette(
        background = rgb(0xEDF0F4),
        surface = rgb(0xFFFFFF),
        surfaceContainerLowest = rgb(0xFFFFFF),
        surfaceContainerLow = rgb(0xF2F3F6),
        surfaceContainer = rgb(0xECEEF2),
        surfaceContainerHigh = rgb(0xE4E6EB),
        surfaceContainerHighest = rgb(0xDDE0E5),
        onSurface = rgb(0x191C20),
        onSurfaceVariant = rgb(0x464A52),
        outline = rgb(0x74777F),
        outlineVariant = rgb(0xC6CAD2),
        primary = rgb(0x005AC1),
        onPrimary = rgb(0xFFFFFF),
        primaryContainer = rgb(0xD7E3FA),
        onPrimaryContainer = rgb(0x002A5C),
        secondary = rgb(0x555F6D),
        onSecondary = rgb(0xFFFFFF),
        secondaryContainer = rgb(0xDDE2EC),
        onSecondaryContainer = rgb(0x131C28),
        kcalGood = rgb(0x1B7A3E),
        goodContainer = rgb(0xCDEED5),
        onGoodContainer = rgb(0x07371A),
        kcalWarning = rgb(0x8A5300),
        warnContainer = rgb(0xFFDFBA),
        onWarnContainer = rgb(0x402900),
        kcalOver = rgb(0xB3261E),
        overContainer = rgb(0xFFDAD6),
        onOverContainer = rgb(0x410002),
        protein = rgb(0x1565C0),
        proteinContainer = rgb(0xD7E7FF),
        onProteinContainer = rgb(0x0A2E5C),
        fat = rgb(0xA05A00),
        fatContainer = rgb(0xFFE0BF),
        onFatContainer = rgb(0x4A2B00),
        carbs = rgb(0x6A3CC7),
        carbsContainer = rgb(0xE9DEFF),
        onCarbsContainer = rgb(0x26105C),
        stepsAccent = rgb(0x00796B),
        stepsContainer = rgb(0xBFE9E2),
        onStepsContainer = rgb(0x004038),
        srcHc = rgb(0x005AC1),
        srcHcContainer = rgb(0xD7E3FA),
        onSrcHcContainer = rgb(0x002A5C),
        srcSensor = rgb(0x4F46B4),
        srcSensorContainer = rgb(0xE2E0FF),
        onSrcSensorContainer = rgb(0x1B1760),
        srcZip = rgb(0x8A5300),
        srcZipContainer = rgb(0xF1E2C3),
        onSrcZipContainer = rgb(0x4A3617),
        srcManual = rgb(0x55595F),
        srcManualContainer = rgb(0xE2E4E9),
        onSrcManualContainer = rgb(0x464A52),
        ringTrack = rgb(0xE8EAEE),
        scrim = 0x99000000.toInt(), // #000000, 60 %
        snackbarBg = rgb(0x2B2F36),
        snackbarText = rgb(0xF2F2F7),
        snackbarAction = rgb(0xA8C7FF),
        bannerWarnBg = rgb(0xFFF0DC),
        bannerWarnText = rgb(0x5C3A00),
        bannerErrBg = rgb(0xFFEBE8),
        bannerErrText = rgb(0x7A1710),
        link = rgb(0x005AC1),
    )

    /** DARK — UI-DOC §1.1, таблица DARK (hex дословно). */
    val Dark = MyFitPalette(
        background = rgb(0x101317),
        surface = rgb(0x171A1E),
        surfaceContainerLowest = rgb(0x121418),
        surfaceContainerLow = rgb(0x1B1F24),
        surfaceContainer = rgb(0x1E2228),
        surfaceContainerHigh = rgb(0x272B31),
        surfaceContainerHighest = rgb(0x2F343B),
        onSurface = rgb(0xE2E3E8),
        onSurfaceVariant = rgb(0xC2C6CE),
        outline = rgb(0x8E9199),
        outlineVariant = rgb(0x44484F),
        primary = rgb(0xA8C7FF),
        onPrimary = rgb(0x002F5B),
        primaryContainer = rgb(0x173253),
        onPrimaryContainer = rgb(0xD7E3FA),
        secondary = rgb(0xC2C7D2),
        onSecondary = rgb(0x2C313C),
        secondaryContainer = rgb(0x424853),
        // derived §1.1: строка DARK secondary не задала onSecondaryContainer —
        // взят светлый тон семейства secondaryContainer (#DDE2EC); контраст на
        // #424853 = 7.1:1 (тест PaletteContrastTest).
        onSecondaryContainer = rgb(0xDDE2EC),
        kcalGood = rgb(0x7FDB96),
        goodContainer = rgb(0x0F3520),
        onGoodContainer = rgb(0xB9EDC8),
        kcalWarning = rgb(0xF6C177),
        warnContainer = rgb(0x3C2A0A),
        onWarnContainer = rgb(0xFFDFBA),
        kcalOver = rgb(0xFFB4AB),
        overContainer = rgb(0x4A1A15),
        onOverContainer = rgb(0xFFDAD6),
        protein = rgb(0x8AB6FF),
        proteinContainer = rgb(0x173A63),
        onProteinContainer = rgb(0xA9C9FF),
        fat = rgb(0xF0B479),
        fatContainer = rgb(0x4A2F0A),
        onFatContainer = rgb(0xFFDEB2),
        carbs = rgb(0xC4A9FF),
        carbsContainer = rgb(0x33205E),
        onCarbsContainer = rgb(0xE2D4FF),
        stepsAccent = rgb(0x5FD6C2),
        stepsContainer = rgb(0x0E3B34),
        onStepsContainer = rgb(0xB6EEE4),
        srcHc = rgb(0xA8C7FF),
        srcHcContainer = rgb(0x173253),
        onSrcHcContainer = rgb(0xD7E3FA),
        srcSensor = rgb(0xBDBAFF),
        srcSensorContainer = rgb(0x2A2757),
        onSrcSensorContainer = rgb(0xDDD9FF),
        srcZip = rgb(0xE7C58B),
        srcZipContainer = rgb(0x3C2F18),
        onSrcZipContainer = rgb(0xF1DFBB),
        srcManual = rgb(0xB9BDC5),
        srcManualContainer = rgb(0x2A2E35),
        onSrcManualContainer = rgb(0xC2C6CE),
        ringTrack = rgb(0x33373E),
        scrim = 0xB3000000.toInt(), // #000000, 70 %
        snackbarBg = rgb(0xE5E1E6),
        snackbarText = rgb(0x322F35),
        snackbarAction = rgb(0x004882),
        bannerWarnBg = rgb(0x3C2A0A),
        bannerWarnText = rgb(0xF6C177),
        bannerErrBg = rgb(0x4A1A15),
        bannerErrText = rgb(0xFFB4AB),
        link = rgb(0xA8C7FF),
    )

    /**
     * AMOLED — UI-DOC §1.1: наследует DARK целиком, отличаются только
     * поверхности (перечислены явно; текстовые/семантические = DARK 1:1,
     * «derive» из таблицы §1.1, контрасты на #000000 перепроверены тестом).
     */
    val Amoled = Dark.copy(
        background = rgb(0x000000),
        surface = rgb(0x000000),
        surfaceContainerLowest = rgb(0x000000),
        surfaceContainerLow = rgb(0x0C0F12),
        surfaceContainer = rgb(0x12151A),
        surfaceContainerHigh = rgb(0x191D22),
        surfaceContainerHighest = rgb(0x21252B),
        outlineVariant = rgb(0x3A3E45),
        ringTrack = rgb(0x1F2329),
    )

    fun forMode(mode: ThemeMode): MyFitPalette = when (mode) {
        ThemeMode.LIGHT -> Light
        ThemeMode.DARK -> Dark
        ThemeMode.AMOLED -> Amoled
    }

    fun isDark(mode: ThemeMode): Boolean = mode != ThemeMode.LIGHT
}
