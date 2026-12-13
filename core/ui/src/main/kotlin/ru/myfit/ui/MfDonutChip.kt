package ru.myfit.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp

/**
 * Чистая логика чипа-пончика (AMENDMENTS-V1.3 A-3) — без Compose, host-тест
 * [MfDonutChipLogicTest]. Число в центре чипа: остаток до нормы; при
 * перерасходе — «+N»; при ненагруженной норме (target <= 0) — сам факт
 * (норма ещё не поднята вызывающим — врать про «остаток» нельзя).
 */
object MfDonutChipLogic {

    /** Отношение факт/норма; target <= 0 (норма не загружена) — 0.0. */
    fun ratio(consumed: Double, target: Double): Double =
        if (target > 0.0) consumed / target else 0.0

    /** Заполнение дуги факта: 0..1 (перерасход дальше — акцентом, не дугой). */
    fun donutFraction(consumed: Double, target: Double): Float =
        ratio(consumed, target).toFloat().coerceIn(0f, 1f)

    /** Перерасход: факт строго больше загруженной нормы. */
    fun isOver(consumed: Double, target: Double): Boolean =
        target > 0.0 && consumed > target

    /**
     * Подпись центра чипа: остаток `(target - consumed)` усечённо до целого;
     * перерасход — «+N»; target <= 0 — сам факт (нормы нет — показываем факт).
     */
    fun remainingLabel(consumed: Double, target: Double): String = when {
        target <= 0.0 -> consumed.toInt().toString()
        consumed > target -> "+" + (consumed - target).toInt().toString()
        else -> (target - consumed).toInt().toString()
    }
}

/**
 * Чип-пончик «потреблено/осталось» (AMENDMENTS-V1.3 A-3; ряд ккал/Б/Ж/У
 * и «нагрузка» в шапке Дневника): трек-окружность + дуга факта поверх,
 * дуга рисуется drawBehind по геометрии кольца KcalRing (DiaryScreen), без
 * отдельного Canvas. Макрос-подпись сверху ([label]), в центре — остаток
 * числом ([MfType.numberSmall]); перерасход — дуга целиком [overColor] и
 * «+N» в центре. Размеры — токены [MfSize] (chipDonutD/chipDonutStroke),
 * визуал масштабируется ×min(fontScale, 1.5) — доктрина кольца §2.1.
 *
 * @param arcColor цвет дуги в штатном диапазоне (роль макроса/шагов палитры).
 * @param overColor акцент перерасхода (kcalOver).
 * @param subLabel необязательная подпись под кольцом (например источник шагов).
 */
@Composable
fun MfDonutChip(
    label: String,
    consumed: Double,
    target: Double,
    arcColor: Color,
    overColor: Color,
    modifier: Modifier = Modifier,
    subLabel: String? = null,
    a11yLabel: String = label,
) {
    val palette = LocalMfPalette.current
    val track = Color(palette.ringTrack)
    val fraction = MfDonutChipLogic.donutFraction(consumed, target)
    val over = MfDonutChipLogic.isOver(consumed, target)
    val center = MfDonutChipLogic.remainingLabel(consumed, target)
    // ×min(fontScale, 1.5) — как масштаб кольца (комментарий MfSize.ringD):
    // FD-20 (fontScale 200) не должен рвать геометрию, а Row чипов рядом
    // уходит в горизонтальный скролл.
    val fontScale = LocalDensity.current.fontScale
    val scale = 1f + (fontScale - 1f).coerceIn(0f, 0.5f)
    val donutD: Dp = MfSize.chipDonutD * scale
    val strokeW: Dp = MfSize.chipDonutStroke * scale
    val desc = if (target > 0.0) {
        "$a11yLabel: $center" + (if (over) " сверх нормы" else " осталось")
    } else {
        "$a11yLabel: $center (норма не задана)"
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MfType.labelInline,
            color = Color(palette.onSurfaceVariant),
        )
        Box(
            modifier = Modifier
                .size(donutD)
                .clearAndSetSemantics { contentDescription = desc }
                .drawBehind {
                    val s = strokeW.toPx()
                    val inset = s / 2f
                    val d = this.size.width - inset * 2f
                    val topLeft = Offset(inset, inset)
                    val arcSize = Size(d, d)
                    // Трек — полная окружность (как в KcalRing, DiaryScreen).
                    drawArc(
                        color = track,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = s, cap = StrokeCap.Round),
                        size = arcSize,
                        topLeft = topLeft,
                    )
                    if (fraction > 0f) {
                        drawArc(
                            color = if (over) overColor else arcColor,
                            startAngle = -90f,
                            sweepAngle = 360f * fraction,
                            useCenter = false,
                            style = Stroke(width = s, cap = StrokeCap.Round),
                            size = arcSize,
                            topLeft = topLeft,
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = center,
                style = MfType.numberSmall,
                color = if (over) overColor else Color(palette.onSurface),
            )
        }
        if (subLabel != null) {
            // Подпись-источник (например «Health Connect») — минимальный
            // типо-токен §1.2, дыхалка s1 от кольца.
            Spacer(Modifier.height(MfSpace.s1))
            Text(
                text = subLabel,
                style = MfType.labelInline,
                color = Color(palette.onSurfaceVariant),
            )
        }
    }
}
