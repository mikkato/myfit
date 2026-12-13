package ru.myfit.charts.compose

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import ru.myfit.charts.ChartCanvas

/**
 * Backend #1 (CHARTS-DESIGN C-3): ChartCanvas поверх Compose DrawScope.
 * Текст — no-op: на экране подписи рисует вызывающий слой `Text` поверх
 * Canvas (доктрина WeightScreen «холст текст не рисует»). Штриховка —
 * диагональные линии внутри прямоугольника (тот же примитив, что и всё
 * остальное, — новых слоёв не заводим).
 */
class DrawScopePainter(private val scope: DrawScope) : ChartCanvas {

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, widthPx: Float, colorArgb: Int, dash: FloatArray?) {
        scope.drawLine(
            color = Color(colorArgb),
            start = Offset(x1, y1),
            end = Offset(x2, y2),
            strokeWidth = widthPx,
            cap = StrokeCap.Butt,
            pathEffect = dash?.let { PathEffect.dashPathEffect(it, 0f) },
        )
    }

    override fun path(points: List<Pair<Float, Float>>, widthPx: Float, colorArgb: Int, dash: FloatArray?) {
        if (points.size < 2) return
        val p = Path()
        points.forEachIndexed { i, (x, y) ->
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        scope.drawPath(
            path = p,
            color = Color(colorArgb),
            style = Stroke(
                width = widthPx,
                cap = StrokeCap.Round,
                pathEffect = dash?.let { PathEffect.dashPathEffect(it, 0f) },
            ),
        )
    }

    override fun filledRect(x: Float, y: Float, w: Float, h: Float, colorArgb: Int, cornerPx: Float) {
        if (w <= 0f || h <= 0f) return
        scope.drawRoundRect(
            color = Color(colorArgb),
            topLeft = Offset(x, y),
            size = androidx.compose.ui.geometry.Size(w, h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerPx, cornerPx),
        )
    }

    override fun filledCircle(cx: Float, cy: Float, rPx: Float, colorArgb: Int) {
        scope.drawCircle(color = Color(colorArgb), radius = rPx, center = Offset(cx, cy))
    }

    override fun arc(cx: Float, cy: Float, rPx: Float, startDeg: Float, sweepDeg: Float, widthPx: Float, colorArgb: Int) {
        scope.drawArc(
            color = Color(colorArgb),
            startAngle = startDeg,
            sweepAngle = sweepDeg,
            useCenter = false,
            topLeft = Offset(cx - rPx, cy - rPx),
            size = androidx.compose.ui.geometry.Size(rPx * 2f, rPx * 2f),
            style = Stroke(width = widthPx, cap = StrokeCap.Round),
        )
    }

    /** Штриховка NULL-стадии/дыры: рамка + диагонали с шагом ~ ширины/3. */
    override fun hatchRect(x: Float, y: Float, w: Float, h: Float, colorArgb: Int) {
        if (w <= 0f || h <= 0f) return
        val c = Color(colorArgb)
        scope.drawRect(color = c, topLeft = Offset(x, y), size = androidx.compose.ui.geometry.Size(w, h), style = Stroke(width = 1f))
        val step = (w / 3f).coerceAtLeast(4f)
        var sx = x - h
        while (sx < x + w) {
            val x1 = sx.coerceAtLeast(x)
            val x2 = (sx + h).coerceAtMost(x + w)
            scope.drawLine(c, Offset(x1, y + (x1 - sx)), Offset(x2, y + (x2 - sx)), 1f)
            sx += step
        }
    }

    /** Экран: текст рисует Text поверх Canvas (here — no-op, §7). */
    override fun text(s: String, x: Float, y: Float, sizePx: Float, colorArgb: Int) = Unit
}
