package ru.myfit.ui

import androidx.compose.foundation.background
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/**
 * true — внутри стеклянного листа тела [MfOverlayScreen] (аудит 14.12,
 * волна 2 «двойное стекло»): каркас оверлея уже кладёт контент на
 * glassCard(shapeLg), поэтому вложенные glassCard/FormSection внутри
 * оверлея становятся карточкой-в-карточке. Флаг ставит MfOverlayScreen,
 * [glassCard] при нём — no-op (тон, тень и кромка не рисуются).
 * Плашки MfWarnPlate/MfBadge и прочие непрозрачные подложки не затронуты.
 */
val LocalMfInOverlay = staticCompositionLocalOf { false }

/**
 * §1.8 «Стекло и воздух» (вставка декабря 2026): стеклянная подложка карточек
 * и панелей вместо жёстких бордеров — полупрозрачная поверхность из существующих
 * ролей палитры §1.1 (alpha-токены [MfGlass]), тонкая светлая кромка сверху
 * (white alpha) и мягкая тень elevation 6dp rgba(20,22,30,0.10). Никаких новых
 * цветов: light — surface × [MfGlass.fillLight], dark/amoled — surfaceContainer
 * × [MfGlass.fillDark] (режим берётся из [LocalThemeMode], как MyFitTheme).
 *
 * @param shape радиус; по умолчанию MfRadius.shapeCard (= md, §1.4).
 * Внутри стеклянного листа оверлея ([LocalMfInOverlay]) — no-op, чтобы
 * каркас оверлея и секция формы не давали «стекло в стекле» (аудит 14.12).
 */
fun Modifier.glassCard(
    shape: RoundedCornerShape = MfRadius.shapeCard,
): Modifier = composed {
    // Внутри оверлея стекло не дублируем — см. LocalMfInOverlay.
    if (LocalMfInOverlay.current) return@composed this
    val dark = ru.myfit.model.MyFitPalettes.isDark(LocalThemeMode.current)
    val palette = LocalMfPalette.current
    val fill = if (dark) {
        Color(palette.surfaceContainer).copy(alpha = MfGlass.fillDark)
    } else {
        Color(palette.surface).copy(alpha = MfGlass.fillLight)
    }
    val edgeAlpha = if (dark) MfGlass.edgeDark else MfGlass.edgeLight
    this
        // Тень под стеклом: rgba(20,22,30,0.10) @ 6dp — токены MfGlass (§1.8).
        .shadow(
            elevation = MfGlass.elevation,
            shape = shape,
            clip = false,
            ambientColor = MfGlass.shadowColor,
            spotColor = MfGlass.shadowColor,
        )
        .clip(shape)
        .background(fill)
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        // Верхняя кромка 1dp white alpha поверх контента — светлая грань «стекла».
        .drawWithContent {
            drawContent()
            val w = MfGlass.edgeWidth.toPx()
            drawLine(
                color = MfGlass.edgeColor.copy(alpha = edgeAlpha),
                start = Offset(w / 2f, w / 2f),
                end = Offset(size.width - w / 2f, w / 2f),
                strokeWidth = w,
            )
        }
}

/**
 * Подложка-плашка под оригинальной цветной пиктограммой (§1.8): скруглённый
 * квадрат surface alpha ([MfGlass.fillLight]/[MfGlass.fillDark] по теме) —
 * как подложка тайла; даёт читаемость цветных растров на любом фоне навбара,
 * FAB и топбара. Плашка [plaque] dp центрируется в слоте; слот не расширяется
 * (хит-правило §5.2 задаёт размер вызывающий: Box/IconButton 48dp).
 */
fun Modifier.glassIconPlaque(
    plaque: Dp,
    corner: Dp = MfRadius.md,
): Modifier = composed {
    val density = LocalDensity.current
    val dark = ru.myfit.model.MyFitPalettes.isDark(LocalThemeMode.current)
    val palette = LocalMfPalette.current
    // light — surface поверх серого фона; dark/amoled — surfaceContainerHigh
    // (на navBar surface тоны surfaceContainer неразличимы — читаемость
    // цветных растров обязательна, §1.8).
    val fill = if (dark) {
        // приёмка тёмной темы: surfaceContainerHigh @0.66 тонул в nav-bar —
        // highest + плотнее (читаемость цветных растров обязательна, §1.8)
        Color(palette.surfaceContainerHighest).copy(alpha = 0.88f)
    } else {
        Color(palette.surface).copy(alpha = MfGlass.fillLight)
    }
    this.drawBehind {
        val side = with(density) { plaque.toPx() }
        drawRoundRect(
            color = fill,
            topLeft = Offset((size.width - side) / 2f, (size.height - side) / 2f),
            size = Size(side, side),
            cornerRadius = CornerRadius(with(density) { corner.toPx() }),
        )
    }
}
