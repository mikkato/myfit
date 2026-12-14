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
import ru.myfit.model.MyFitPalette
import ru.myfit.model.MyFitPalettes
import ru.myfit.model.ThemeMode

/**
 * Дизайн-система myfit: одна точка правды для цвета и типографики.
 * Палитры light/dark/amoled (UI-DOC §1.1, FROZEN) живут в :core:model
 * (чистый Kotlin); здесь — маппинг в роли Material 3 и CompositionLocal
 * [LocalMfPalette] (UI-DOC §6.2 п.4: компоненты берут цвета исключительно из
 * LocalMfPalette; ColorScheme построен из той же MfPalette — единственный
 * источник правды для нативных M3-компонентов).
 *
 * Исторический дубль MfSpacing удалён (найдётки аудита M6): отступы — только
 * MfSpace/MfSize (UI-DOC §1.3/§1.7).
 */

/** Относительная яркость фона палитры (для dark-признака override-темы). */
private fun lumOf(argb: Int): Double {
    fun lin(sh: Int): Double {
        val v = (argb shr sh and 0xFF) / 255.0
        return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * lin(16) + 0.7152 * lin(8) + 0.0722 * lin(0)
}

private fun MyFitPalette.toColorScheme(dark: Boolean) =
    (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = Color(primary),
        onPrimary = Color(onPrimary),
        primaryContainer = Color(primaryContainer),
        onPrimaryContainer = Color(onPrimaryContainer),
        secondary = Color(secondary),
        onSecondary = Color(onSecondary),
        secondaryContainer = Color(secondaryContainer),
        onSecondaryContainer = Color(onSecondaryContainer),
        background = Color(background),
        onBackground = Color(onSurface), // onBackground = onSurface (§1.1 одна роль)
        surface = Color(surface),
        onSurface = Color(onSurface),
        onSurfaceVariant = Color(onSurfaceVariant),
        surfaceContainerLowest = Color(surfaceContainerLowest),
        surfaceContainerLow = Color(surfaceContainerLow),
        surfaceContainer = Color(surfaceContainer),
        surfaceContainerHigh = Color(surfaceContainerHigh),
        surfaceContainerHighest = Color(surfaceContainerHighest),
        // M3 surfaceVariant — deprecated-роль; держим surfaceContainer как
        // тон-подложку, чтобы устаревшие вызовы (DiaryScreen track) выглядели
        // по §1.1 до чистки литералов родителем.
        surfaceVariant = Color(surfaceContainer),
        outline = Color(outline),
        outlineVariant = Color(outlineVariant),
        error = Color(kcalOver),
        onError = Color(onOverContainer),
        errorContainer = Color(overContainer),
        onErrorContainer = Color(onOverContainer),
        scrim = Color(scrim),
        inverseSurface = Color(snackbarBg),
        inverseOnSurface = Color(snackbarText),
        // inversePrimary = primary противоположной темы (hex только из палитр, §6.2 п.1).
        inversePrimary = Color(
            if (dark) MyFitPalettes.Light.primary else MyFitPalettes.Dark.primary,
        ),
    )

/**
 * CompositionLocal палитры (UI-DOC §6.2 п.4). Дефолт — Light; MyFitTheme
 * кладёт разрешённую. Значение по умолчанию не null, чтобы preview-коды
 * падали заметно, а не тихо.
 */
val LocalMfPalette = staticCompositionLocalOf { MyFitPalettes.Light }

val LocalThemeMode = staticCompositionLocalOf { ThemeMode.LIGHT }

private val MfShapes = Shapes(
    extraSmall = MfRadius.shapeXs,
    small = MfRadius.shapeSm,
    medium = MfRadius.shapeMd,
    large = MfRadius.shapeLg,
    extraLarge = MfRadius.shapeLg,
)

/**
 * @param mode LIGHT/DARK/AMOLED; null = следовать системной теме
 * (тёмная → dark; AMOLED выбирается явно из настроек — UI-DOC §1.1).
 * @param paletteOverride палитра темы из [ru.myfit.model.ThemeCatalog]
 * (правка 13.12: Omarchy-темы). non-null вытесняет [mode]-палитру; dark-признак
 * выводится по яркости фона (статус-бар/нативные роли).
 */
@Composable
fun MyFitTheme(
    mode: ThemeMode? = null,
    paletteOverride: MyFitPalette? = null,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val resolved = mode ?: if (systemDark) ThemeMode.DARK else ThemeMode.LIGHT
    val palette = paletteOverride ?: MyFitPalettes.forMode(resolved)
    val dark = paletteOverride?.let { lumOf(it.background) < 0.4 } ?: MyFitPalettes.isDark(resolved)
    val scheme = palette.toColorScheme(dark = dark)

    // Статус-бар подхватывает фон темы (порт поведения MaTheme с LocalView).
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) {
        val window = (androidx.compose.ui.platform.LocalContext.current as? android.app.Activity)?.window
        if (window != null) {
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    CompositionLocalProvider(
        LocalMfPalette provides palette,
        LocalThemeMode provides resolved,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = MfTypography,
            shapes = MfShapes,
            content = content,
        )
    }
}
