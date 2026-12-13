package ru.myfit.model

/**
 * Каталог тем оформления (правка 13.12: ручной выбор темы, палитры — из
 * каталога Omarchy, https://omarchy.org, MIT). Каждая тема задаёт ядро
 * (фон/текст/акцент + 16-ка ANSI); полная палитра токенов §1.1 выводится
 * деривацией ([ThemeCatalog.build]), WCAG-пары закреплены тестом
 * ThemeCatalogContrastTest.
 */
@Suppress("LongParameterList")
data class ThemeSpec(
    val id: String,
    /** Отображаемое имя — собственное имя темы (латиницей, как в Omarchy). */
    val name: String,
    val dark: Boolean,
    val bg: Int,
    val fg: Int,
    val accent: Int,
    val red: Int? = null,
    val green: Int? = null,
    val yellow: Int? = null,
    val purple: Int? = null,
    val teal: Int? = null,
)

private const val OPAQ = 0xFF000000L

private fun c(hex: Int): Int = (OPAQ or hex.toLong()).toInt()

private fun clamp(v: Double): Int = Math.round(v).toInt().coerceIn(0, 255)

/** Смешение двух цветов (t=0 → a, t=1 → b), по каналам sRGB напрямую. */
private fun mix(a: Int, b: Int, t: Double): Int {
    val tt = t.coerceIn(0.0, 1.0)
    fun ch(sh: Int) = clamp(
        ((a shr sh and 0xFF) * (1 - tt) + (b shr sh and 0xFF) * tt),
    )
    return (OPAQ or (ch(16).toLong() shl 16) or (ch(8).toLong() shl 8) or ch(0).toLong()).toInt()
}

private fun relLum(argb: Int): Double {
    fun lin(sh: Int): Double {
        val v = (argb shr sh and 0xFF) / 255.0
        return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * lin(16) + 0.7152 * lin(8) + 0.0722 * lin(0)
}

private fun contrastOf(a: Int, b: Int): Double {
    val la = relLum(a)
    val lb = relLum(b)
    return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05)
}

object ThemeCatalog {

    /**
     * Встроенные темы (в alfa-order в Настройках). null theme_id в настройках —
     * классическая палитра myfit (UI-DOC §1.1, FROZEN) через ThemeMode.
     * Значения ядер — дословные hex тем Omarchy (catppuccin, tokyo-night,
     * gruvbox, everforest, nord, kanagawa, matte-black, ristretto,
     * rose-pine/-dark, flexoki-light).
     */
    val themes: List<ThemeSpec> = listOf(
        ThemeSpec("catppuccin", "Catppuccin Mocha", true,
            c(0x1E1E2E), c(0xCDD6F4), c(0x89B4FA),
            red = c(0xF38BA8), green = c(0xA6E3A1), yellow = c(0xF9E2AF),
            purple = c(0xF5C2E7), teal = c(0x94E2D5)),
        ThemeSpec("catppuccin-latte", "Catppuccin Latte", false,
            c(0xEFF1F5), c(0x4C4F69), c(0x1E66F5),
            red = c(0xD20F39), green = c(0x40A02B), yellow = c(0xDF8E1D),
            purple = c(0xEA76CB), teal = c(0x179299)),
        ThemeSpec("tokyo-night", "Tokyo Night", true,
            c(0x1A1B26), c(0xA9B1D6), c(0x7AA2F7),
            red = c(0xF7768E), green = c(0x9ECE6A), yellow = c(0xE0AF68),
            purple = c(0xAD8EE6), teal = c(0x449DAB)),
        ThemeSpec("gruvbox", "Gruvbox", true,
            c(0x282828), c(0xD4BE98), c(0x7DAEA3),
            red = c(0xEA6962), green = c(0xA9B665), yellow = c(0xD8A657),
            purple = c(0xD3869B), teal = c(0x89B482)),
        ThemeSpec("everforest", "Everforest", true,
            c(0x2D353B), c(0xD3C6AA), c(0x7FBBB3),
            red = c(0xE67E80), green = c(0xA7C080), yellow = c(0xDBBC7F),
            purple = c(0xD699B6), teal = c(0x83C092)),
        ThemeSpec("nord", "Nord", true,
            c(0x2E3440), c(0xD8DEE9), c(0x81A1C1),
            red = c(0xBF616A), green = c(0xA3BE8C), yellow = c(0xEBCB8B),
            purple = c(0xB48EAD), teal = c(0x88C0D0)),
        ThemeSpec("kanagawa", "Kanagawa", true,
            c(0x1F1F28), c(0xDCD7BA), c(0x7E9CD8),
            red = c(0xC34043), green = c(0x76946A), yellow = c(0xC0A36E),
            purple = c(0x957FB8), teal = c(0x6A9589)),
        ThemeSpec("matte-black", "Matte Black", true,
            c(0x121212), c(0xBEBEBE), c(0xE68E0D),
            red = c(0xD35F5F), green = c(0x6FA560), yellow = c(0xFFC107),
            purple = c(0xB07AC0), teal = c(0x4FB3BF)),
        ThemeSpec("ristretto", "Ristretto", true,
            c(0x2C2525), c(0xE6D9DB), c(0xF38D70),
            red = c(0xFD6883), green = c(0xDDA788), yellow = c(0xF9CC6C),
            purple = c(0xA8A9EB), teal = c(0x85DACC)),
        ThemeSpec("rose-pine", "Rosé Pine", false,
            c(0xFAF4ED), c(0x575279), c(0x56949F),
            red = c(0xB4637A), green = c(0x286983), yellow = c(0xEA9D34),
            purple = c(0x907AA9), teal = c(0x56949F)),
        ThemeSpec("rose-pine-dark", "Rosé Pine Moon", true,
            c(0x191724), c(0xE0DEF4), c(0xEBBCBA),
            red = c(0xEB6F92), green = c(0x31748F), yellow = c(0xF6C177),
            purple = c(0xC4A7E7), teal = c(0x9CCFD8)),
        ThemeSpec("flexoki-light", "Flexoki", false,
            c(0xFFFCF0), c(0x100F0F), c(0x205EA6),
            red = c(0xD14D41), green = c(0x879A39), yellow = c(0xD0A215),
            purple = c(0xCE5D97), teal = c(0x3B8EE0)),
    )

    val defaultId: String? = null

    fun byId(id: String?): ThemeSpec? = themes.firstOrNull { it.id == id }

    /**
     * Палитра темы по id; null id / неизвестный id → null (зовущий падает на
     * классическую MyFitPalettes.forMode).
     */
    fun resolve(id: String?): MyFitPalette? = byId(id)?.let { build(it) }

    // ── деривация ────────────────────────────────────────────────────────────

    /**
     * Полная палитра §1.1 из ядра темы. Инварианты (тест
     * ThemeCatalogContrastTest): все текстовые пары ≥ 4.5:1; первичный на
     * фоне ≥ 3:1; контейнеры тонированы и держат свой текст.
     */
    @Suppress("LongMethod")
    fun build(s: ThemeSpec): MyFitPalette {
        val ink = if (s.dark) c(0xFFFFFF) else c(0x000000)

        // Текст: исходный fg темы, добиваем контраст к поверхностям.
        val onSurface = ensureContrast(s.fg, s.bg, 7.0, ink)
        val onVariant = ensureContrast(s.fg, s.bg, 4.6, ink)

        val surface = mix(s.bg, s.fg, if (s.dark) 0.055 else 0.045)
        val contLow = mix(s.bg, s.fg, if (s.dark) 0.09 else 0.07)
        val cont = mix(s.bg, s.fg, if (s.dark) 0.13 else 0.10)
        val contHigh = mix(s.bg, s.fg, if (s.dark) 0.18 else 0.14)
        val contHighest = mix(s.bg, s.fg, if (s.dark) 0.24 else 0.19)

        val outline = ensureContrast(mix(onVariant, s.bg, 0.25), s.bg, 3.0, ink)
        val outlineVariant = mix(onVariant, s.bg, 0.55)

        val primary = ensureContrast(s.accent, s.bg, 3.2, if (s.dark) c(0xFFFFFF) else s.fg)
        val onPrimary = bestText(primary, s.fg, ink)
        val (pc, onPc) = tint(primary, s.bg, s.fg, ink, 0.72)

        val secondaryBase = s.teal ?: mix(s.accent, greenFallback(s.dark), 0.5)
        val secondary = ensureContrast(secondaryBase, s.bg, 3.2, ink)
        val onSecondary = bestText(secondary, s.fg, ink)
        val (sc, onSc) = tint(secondary, s.bg, s.fg, ink, 0.74)

        val good = ensureContrast(s.green ?: greenFallback(s.dark), s.bg, 3.2, ink)
        val (goodC, onGoodC) = tint(good, s.bg, s.fg, ink, 0.74)
        val warn = ensureContrast(s.yellow ?: amberFallback(s.dark), s.bg, 3.0, ink)
        val (warnC, onWarnC) = tint(warn, s.bg, s.fg, ink, 0.74)
        val over = ensureContrast(s.red ?: redFallback(s.dark), s.bg, 3.2, ink)
        val (overC, onOverC) = tint(over, s.bg, s.fg, ink, 0.76)

        val protein = ensureContrast(blueFallback(s.dark), s.bg, 3.0, ink)
        val (proteinC, onProteinC) = tint(protein, s.bg, s.fg, ink, 0.76)
        val fat = warn
        val (fatC, onFatC) = tint(fat, s.bg, s.fg, ink, 0.74)
        val carbs = ensureContrast(s.purple ?: purpleFallback(s.dark), s.bg, 3.0, ink)
        val (carbsC, onCarbsC) = tint(carbs, s.bg, s.fg, ink, 0.76)
        val steps = ensureContrast(s.teal ?: tealFallback(s.dark), s.bg, 3.0, ink)
        val (stepsC, onStepsC) = tint(steps, s.bg, s.fg, ink, 0.74)

        val srcHc = primary
        val (srcHcC, onSrcHcC) = pc to onPc
        val srcSensor = carbs
        val (srcSensorC, onSrcSensorC) = carbsC to onCarbsC
        val srcZip = warn
        val (srcZipC, onSrcZipC) = warnC to onWarnC
        val srcManual = onVariant
        val (srcManualC, onSrcManualC) =
            tint(mix(onVariant, s.accent, 0.15), s.bg, s.fg, ink, 0.80)

        // Снекбар — инверсная плашка: на светлой теме она тёмная, значит и
        // текст/экшен — светлые (ink темы здесь направлен «внутрь» фона).
        val snackInk = if (s.dark) s.fg else c(0xFFFFFF)
        val snackbarBg = if (s.dark) mix(s.fg, s.bg, 0.88) else mix(s.bg, s.fg, 0.88)
        val snackbarText = ensureContrast(s.fg, snackbarBg, 4.8, snackInk)
        val snackbarAction = ensureContrast(mix(s.accent, snackInk, 0.25), snackbarBg, 4.8, snackInk)

        val bannerWarnBg = mix(warn, s.bg, if (s.dark) 0.78 else 0.82)
        val bannerWarnText = ensureContrast(if (s.dark) warn else c(0x3A2A00), bannerWarnBg, 4.6, ink)
        val bannerErrBg = mix(over, s.bg, if (s.dark) 0.78 else 0.84)
        val bannerErrText = ensureContrast(if (s.dark) over else c(0x4A120C), bannerErrBg, 4.6, ink)

        return MyFitPalette(
            background = s.bg,
            surface = surface,
            surfaceContainerLowest = surface,
            surfaceContainerLow = contLow,
            surfaceContainer = cont,
            surfaceContainerHigh = contHigh,
            surfaceContainerHighest = contHighest,
            onSurface = onSurface,
            onSurfaceVariant = onVariant,
            outline = outline,
            outlineVariant = outlineVariant,
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = pc,
            onPrimaryContainer = onPc,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = sc,
            onSecondaryContainer = onSc,
            kcalGood = good,
            goodContainer = goodC,
            onGoodContainer = onGoodC,
            kcalWarning = warn,
            warnContainer = warnC,
            onWarnContainer = onWarnC,
            kcalOver = over,
            overContainer = overC,
            onOverContainer = onOverC,
            protein = protein,
            proteinContainer = proteinC,
            onProteinContainer = onProteinC,
            fat = fat,
            fatContainer = fatC,
            onFatContainer = onFatC,
            carbs = carbs,
            carbsContainer = carbsC,
            onCarbsContainer = onCarbsC,
            stepsAccent = steps,
            stepsContainer = stepsC,
            onStepsContainer = onStepsC,
            srcHc = srcHc,
            srcHcContainer = srcHcC,
            onSrcHcContainer = onSrcHcC,
            srcSensor = srcSensor,
            srcSensorContainer = srcSensorC,
            onSrcSensorContainer = onSrcSensorC,
            srcZip = srcZip,
            srcZipContainer = srcZipC,
            onSrcZipContainer = onSrcZipC,
            srcManual = srcManual,
            srcManualContainer = srcManualC,
            onSrcManualContainer = onSrcManualC,
            ringTrack = mix(s.bg, s.fg, if (s.dark) 0.14 else 0.11),
            scrim = 0x99000000.toInt(),
            snackbarBg = snackbarBg,
            snackbarText = snackbarText,
            snackbarAction = snackbarAction,
            bannerWarnBg = bannerWarnBg,
            bannerWarnText = bannerWarnText,
            bannerErrBg = bannerErrBg,
            bannerErrText = bannerErrText,
            link = ensureContrast(s.accent, s.bg, 4.5, ink),
        )
    }

    /** Подогнанный тон-контейнер (роль смешана с фоном) + читаемый текст на нём. */
    private fun tint(role: Int, bg: Int, fg: Int, ink: Int, t: Double): Pair<Int, Int> {
        val container = mix(role, bg, t)
        return container to bestText(container, fg, ink)
    }

    /** Текст на `on`: светлый/тёмный/родной fg — whichever контрастнее (пол ≥ 4.5). */
    private fun bestText(on: Int, fg: Int, ink: Int): Int {
        val black = c(0x000000)
        val white = c(0xFFFFFF)
        val candidates = listOf(fg, ink, black, white)
            .map { ensureContrast(it, on, 4.5, if (relLum(on) > 0.4) black else white) }
            .maxByOrNull { contrastOf(it, on) } ?: white
        return candidates
    }

    /** Двигает `color` к `ink`, пока контраст с `bg` не ≥ `min`. */
    private fun ensureContrast(color: Int, bg: Int, min: Double, ink: Int): Int {
        var out = color
        var step = 0
        while (contrastOf(out, bg) < min && step < 60) {
            out = mix(out, ink, 0.05)
            step++
        }
        return out
    }

    private fun greenFallback(dark: Boolean) = if (dark) c(0x81C995) else c(0x2E7D32)
    private fun amberFallback(dark: Boolean) = if (dark) c(0xE5C76B) else c(0xB26A00)
    private fun redFallback(dark: Boolean) = if (dark) c(0xE0726B) else c(0xC1352B)
    private fun purpleFallback(dark: Boolean) = if (dark) c(0xB09CF7) else c(0x6D4FC9)
    private fun tealFallback(dark: Boolean) = if (dark) c(0x6FC7C2) else c(0x00796B)
    private fun blueFallback(dark: Boolean) = if (dark) c(0x82A7F5) else c(0x1565C0)
}
