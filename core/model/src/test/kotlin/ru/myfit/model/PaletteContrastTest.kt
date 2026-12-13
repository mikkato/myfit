package ru.myfit.model

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/**
 * Контраст текстовых пар палитр (UI-DOC §1.1/§5.1: «проверено расчётом WCAG
 * 2.x relative luminance, все пары ≥4.5:1 во всех трёх темах»). Формула
 * WCAG пересчитана здесь независимо от таблицы документа — тест защищает
 * hex-значения Palette.kt от регресса.
 */
class PaletteContrastTest {

    // ── WCAG 2.x ─────────────────────────────────────────────────────────────
    private fun channel(v: Int): Double {
        val c = v / 255.0
        return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }

    private fun luminance(argb: Int): Double {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
    }

    /** Контраст (L1+0.05)/(L2+0.05), WCAG 2.x. */
    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun assertPair(label: String, fg: Int, bg: Int, min: Double = 4.5) {
        val c = contrast(fg, bg)
        assertTrue("$label: контраст ${"%.2f".format(c)}:1 < $min:1", c >= min)
    }

    /** Ключевые текстовые пары одной темы (имена — токены §1.1). */
    private fun checkTextPairs(name: String, p: MyFitPalette) {
        val pairs = listOf(
            "onSurface/background" to (p.onSurface to p.background),
            "onSurface/surface" to (p.onSurface to p.surface),
            "onSurfaceVariant/surfaceContainer" to (p.onSurfaceVariant to p.surfaceContainer),
            "onSurfaceVariant/surface" to (p.onSurfaceVariant to p.surface),
            "primary/surface" to (p.primary to p.surface),
            "onPrimary/primary" to (p.onPrimary to p.primary),
            "onPrimaryContainer/primaryContainer" to (p.onPrimaryContainer to p.primaryContainer),
            "onSecondaryContainer/secondaryContainer" to (p.onSecondaryContainer to p.secondaryContainer),
            "kcalGood/surface" to (p.kcalGood to p.surface),
            "kcalWarning/surface" to (p.kcalWarning to p.surface),
            "kcalOver/surface" to (p.kcalOver to p.surface),
            "onGoodContainer/goodContainer" to (p.onGoodContainer to p.goodContainer),
            "onWarnContainer/warnContainer" to (p.onWarnContainer to p.warnContainer),
            "onOverContainer/overContainer" to (p.onOverContainer to p.overContainer),
            "protein/surface" to (p.protein to p.surface),
            "onProteinContainer/proteinContainer" to (p.onProteinContainer to p.proteinContainer),
            "fat/surface" to (p.fat to p.surface),
            "onFatContainer/fatContainer" to (p.onFatContainer to p.fatContainer),
            "carbs/surface" to (p.carbs to p.surface),
            "onCarbsContainer/carbsContainer" to (p.onCarbsContainer to p.carbsContainer),
            "stepsAccent/surface" to (p.stepsAccent to p.surface),
            "onStepsContainer/stepsContainer" to (p.onStepsContainer to p.stepsContainer),
            "srcHc-para" to (p.onSrcHcContainer to p.srcHcContainer),
            "srcSensor-para" to (p.onSrcSensorContainer to p.srcSensorContainer),
            "srcZip-para" to (p.onSrcZipContainer to p.srcZipContainer),
            "srcManual-para" to (p.onSrcManualContainer to p.srcManualContainer),
            "snackbarText/bg" to (p.snackbarText to p.snackbarBg),
            "snackbarAction/bg" to (p.snackbarAction to p.snackbarBg),
            "bannerWarnText/bg" to (p.bannerWarnText to p.bannerWarnBg),
            "bannerErrText/bg" to (p.bannerErrText to p.bannerErrBg),
            "link/surface" to (p.link to p.surface),
        )
        for ((label, pair) in pairs) {
            assertPair("$name: $label", pair.first, pair.second)
        }
    }

    @Test
    fun `light theme text pairs at least 45 to 100`() = checkTextPairs("LIGHT", MyFitPalettes.Light)

    @Test
    fun `dark theme text pairs at least 45 to 100`() = checkTextPairs("DARK", MyFitPalettes.Dark)

    @Test
    fun `amoled theme text pairs at least 45 to 100`() = checkTextPairs("AMOLED", MyFitPalettes.Amoled)

    // ── значимые non-text ≥3:1 (UI-DOC §5.1: рамки/иконки контролов) ────────
    @Test
    fun `outline meets 3 to 1 on surfaces`() {
        assertPair("LIGHT outline/surface", MyFitPalettes.Light.outline, MyFitPalettes.Light.surface, min = 3.0)
        assertPair("DARK outline/surface", MyFitPalettes.Dark.outline, MyFitPalettes.Dark.surface, min = 3.0)
        assertPair("AMOLED outline/surface", MyFitPalettes.Amoled.outline, MyFitPalettes.Amoled.surface, min = 3.0)
    }

    // ── структурные инварианты §1.1 ──────────────────────────────────────────
    @Test
    fun `amoled inherits dark except surfaces`() {
        val d = MyFitPalettes.Dark
        val a = MyFitPalettes.Amoled
        // поверхности — только у AMOLED чёрные/свои (перечислены в §1.1)
        assertTrue(a.background == 0xFF000000.toInt())
        assertTrue(a.surface == 0xFF000000.toInt())
        assertTrue(a.surfaceContainerLowest == 0xFF000000.toInt())
        // семантика идентична DARK
        assertTrue(a.primary == d.primary)
        assertTrue(a.kcalGood == d.kcalGood)
        assertTrue(a.kcalWarning == d.kcalWarning)
        assertTrue(a.kcalOver == d.kcalOver)
        assertTrue(a.protein == d.protein && a.fat == d.fat && a.carbs == d.carbs)
        assertTrue(a.stepsAccent == d.stepsAccent)
        assertTrue(a.onSurface == d.onSurface)
        assertTrue(a.onSurfaceVariant == d.onSurfaceVariant)
    }

    @Test
    fun `macro triad frozen FD_4`() {
        // Light: #1565C0 / #A05A00 / #6A3CC7; Dark: #8AB6FF / #F0B479 / #C4A9FF
        assertTrue(MyFitPalettes.Light.protein == 0xFF1565C0.toInt())
        assertTrue(MyFitPalettes.Light.fat == 0xFFA05A00.toInt())
        assertTrue(MyFitPalettes.Light.carbs == 0xFF6A3CC7.toInt())
        assertTrue(MyFitPalettes.Dark.protein == 0xFF8AB6FF.toInt())
        assertTrue(MyFitPalettes.Dark.fat == 0xFFF0B479.toInt())
        assertTrue(MyFitPalettes.Dark.carbs == 0xFFC4A9FF.toInt())
    }

    @Test
    fun `primary frozen #005AC1 light`() {
        assertTrue(MyFitPalettes.Light.primary == 0xFF005AC1.toInt())
        assertTrue(MyFitPalettes.Light.link == 0xFF005AC1.toInt())
    }

    @Test
    fun `scrim alphas per theme`() {
        // LIGHT 60 % = 0x99, DARK/AMOLED 70 % = 0xB3
        assertTrue(MyFitPalettes.Light.scrim ushr 24 == 0x99)
        assertTrue(MyFitPalettes.Dark.scrim ushr 24 == 0xB3)
        assertTrue(MyFitPalettes.Amoled.scrim ushr 24 == 0xB3)
    }

    @Test
    fun `forMode and isDark mapping`() {
        assertTrue(MyFitPalettes.forMode(ThemeMode.LIGHT) === MyFitPalettes.Light)
        assertTrue(MyFitPalettes.forMode(ThemeMode.DARK) === MyFitPalettes.Dark)
        assertTrue(MyFitPalettes.forMode(ThemeMode.AMOLED) === MyFitPalettes.Amoled)
        assertTrue(!MyFitPalettes.isDark(ThemeMode.LIGHT))
        assertTrue(MyFitPalettes.isDark(ThemeMode.DARK))
        assertTrue(MyFitPalettes.isDark(ThemeMode.AMOLED))
    }
}
