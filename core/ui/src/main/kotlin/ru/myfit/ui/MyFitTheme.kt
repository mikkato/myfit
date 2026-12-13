package ru.myfit.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import ru.myfit.model.MyFitPalette
import ru.myfit.model.MyFitPalettes
import ru.myfit.model.ThemeMode

/**
 * Дизайн-система myfit (порт-шаблон MaTheme донора, ТЗ §3.2): одна точка правды
 * для цвета и типографики. Палитры light/dark/amoled живут в :core:model
 * (чистый Kotlin), здесь — маппинг в роли Material 3. Haze/glass в v1 не берём
 * (заморожено ТЗ §3.2).
 */

private fun colorSchemeFrom(p: MyFitPalette) = lightColorScheme(
    primary = Color(p.primary),
    onPrimary = Color(p.onPrimary),
    secondary = Color(p.secondary),
    onSecondary = Color(p.onSecondary),
    background = Color(p.background),
    onBackground = Color(p.onBackground),
    surface = Color(p.surface),
    onSurface = Color(p.onSurface),
    surfaceVariant = Color(p.surfaceVariant),
    onSurfaceVariant = Color(p.onSurfaceVariant),
    outline = Color(p.outline),
    error = Color(p.error),
    onError = Color(p.onError),
)

private fun colorSchemeDarkFrom(p: MyFitPalette) = darkColorScheme(
    primary = Color(p.primary),
    onPrimary = Color(p.onPrimary),
    secondary = Color(p.secondary),
    onSecondary = Color(p.onSecondary),
    background = Color(p.background),
    onBackground = Color(p.onBackground),
    surface = Color(p.surface),
    onSurface = Color(p.onSurface),
    surfaceVariant = Color(p.surfaceVariant),
    onSurfaceVariant = Color(p.onSurfaceVariant),
    outline = Color(p.outline),
    error = Color(p.error),
    onError = Color(p.onError),
)

/** Шкала отступов 4/8-ритма (по образцу MaSpacing донора). */
object MfSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

private val MfShapes = Shapes()

val LocalThemeMode = staticCompositionLocalOf { ThemeMode.LIGHT }

/**
 * @param mode LIGHT/DARK/AMOLED; null = следовать системной теме
 * (тёмная → dark; AMOLED выбирается явно из настроек в M1+).
 */
@Composable
fun MyFitTheme(
    mode: ThemeMode? = null,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val resolved = mode ?: if (systemDark) ThemeMode.DARK else ThemeMode.LIGHT
    val palette = MyFitPalettes.forMode(resolved)
    val scheme =
        if (MyFitPalettes.isDark(resolved)) colorSchemeDarkFrom(palette) else colorSchemeFrom(palette)

    // Статус-бар подхватывает фон темы (порт поведения MaTheme с LocalView).
    val view = LocalView.current
    if (!view.isInEditMode) {
        val window = (LocalContext.current as? android.app.Activity)?.window
        if (window != null) {
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !MyFitPalettes.isDark(resolved)
            controller.isAppearanceLightNavigationBars = !MyFitPalettes.isDark(resolved)
        }
    }

    CompositionLocalProvider(LocalThemeMode provides resolved) {
        MaterialTheme(
            colorScheme = scheme,
            typography = MfTypography,
            shapes = MfShapes,
            content = content,
        )
    }
}
