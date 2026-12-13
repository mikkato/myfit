package ru.myfit.model

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Гейт каталога тем (правка 13.12): деривированная палитра каждой Omarchy-темы
 * обязана держать WCAG AA на всех текстовых ролях — иначе тема не релизится.
 */
class ThemeCatalogContrastTest {

    private fun lum(argb: Int): Double {
        fun lin(sh: Int): Double {
            val v = (argb shr sh and 0xFF) / 255.0
            return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * lin(16) + 0.7152 * lin(8) + 0.0722 * lin(0)
    }

    private fun ratio(a: Int, b: Int): Double {
        val la = lum(a)
        val lb = lum(b)
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05)
    }

    @Test
    fun `все темы держат WCAG AA на текстовых ролях`() {
        for (spec in ThemeCatalog.themes) {
            val p = ThemeCatalog.build(spec)
            val bg = p.background
            val surf = p.surface
            val pairs45 = listOf(
                "onSurface/bg" to (p.onSurface to bg),
                "onSurface/surface" to (p.onSurface to surf),
                "onSurfaceVariant/bg" to (p.onSurfaceVariant to bg),
                "onPrimary/primary" to (p.onPrimary to p.primary),
                "onPrimaryContainer/pc" to (p.onPrimaryContainer to p.primaryContainer),
                "onSecondaryContainer/sc" to (p.onSecondaryContainer to p.secondaryContainer),
                "onGoodContainer" to (p.onGoodContainer to p.goodContainer),
                "onWarnContainer" to (p.onWarnContainer to p.warnContainer),
                "onOverContainer" to (p.onOverContainer to p.overContainer),
                "onProteinContainer" to (p.onProteinContainer to p.proteinContainer),
                "onFatContainer" to (p.onFatContainer to p.fatContainer),
                "onCarbsContainer" to (p.onCarbsContainer to p.carbsContainer),
                "onStepsContainer" to (p.onStepsContainer to p.stepsContainer),
                "link/bg" to (p.link to bg),
                "snackbar" to (p.snackbarText to p.snackbarBg),
                "snackbarAction/bg" to (p.snackbarAction to p.snackbarBg),
                "bannerWarnText/bg" to (p.bannerWarnText to p.bannerWarnBg),
                "bannerErrText/bg" to (p.bannerErrText to p.bannerErrBg),
                "onSrcHcContainer" to (p.onSrcHcContainer to p.srcHcContainer),
                "onSrcSensorContainer" to (p.onSrcSensorContainer to p.srcSensorContainer),
                "onSrcZipContainer" to (p.onSrcZipContainer to p.srcZipContainer),
                "onSrcManualContainer" to (p.onSrcManualContainer to p.srcManualContainer),
            )
            for ((name, pair) in pairs45) {
                val r = ratio(pair.first, pair.second)
                assertTrue("${spec.id}: $name = ${"%.2f".format(r)} < 4.5", r >= 4.5)
            }
            // графические роли: ≥ 3:1 к фону
            val pairs30 = listOf(
                "primary/bg" to (p.primary to bg),
                "kcalGood/bg" to (p.kcalGood to bg),
                "kcalOver/bg" to (p.kcalOver to bg),
                "outline/bg" to (p.outline to bg),
            )
            for ((name, pair) in pairs30) {
                val r = ratio(pair.first, pair.second)
                assertTrue("${spec.id}: $name = ${"%.2f".format(r)} < 3.0", r >= 3.0)
            }
            // иерархия поверхностей монотонна по яркости (dark — светлеют, light — темнеют)
            val tones = listOf(surf, p.surfaceContainerLow, p.surfaceContainer, p.surfaceContainerHigh, p.surfaceContainerHighest)
            for (i in 1 until tones.size) {
                val rising = lum(tones[i]) > lum(tones[i - 1])
                assertTrue("${spec.id}: тон $i не монотонен", rising == spec.dark)
            }
        }
    }

    @Test
    fun `каталог резолвит известный id и отдаёт null для неизвестного`() {
        assertTrue(ThemeCatalog.byId("tokyo-night")!!.dark)
        assertTrue(!ThemeCatalog.byId("catppuccin-latte")!!.dark)
        assertTrue(ThemeCatalog.resolve("no-such-theme") == null)
        assertTrue(ThemeCatalog.resolve(null) == null)
    }
}
