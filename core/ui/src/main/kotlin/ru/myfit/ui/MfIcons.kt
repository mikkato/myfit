package ru.myfit.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Иконки myfit (порт-шаблон MaIcons донора, ТЗ §3.2): монохромные пиктограммы,
 * сетка 24×24, линия 1.7 dp, скруглённые концы/стыки; геометрия — PathBuilder
 * без зависимости от material-icons (паттерн донора MaIcons.kt). Экраны берут
 * иконки только отсюда: замена набора — в одном месте.
 */
object MfIcons {

    private fun line(name: String, block: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) { block() }
        }.build()

    /** Окружность четырьмя кривыми Безье (kappa-приближение). */
    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        val k = 0.5523f * r
        moveTo(cx, cy - r)
        curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy)
        curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
        curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy)
        curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r)
        close()
    }

    val Add: ImageVector = line("Add") {
        moveTo(12f, 5f); lineTo(12f, 19f)
        moveTo(5f, 12f); lineTo(19f, 12f)
    }

    val Close: ImageVector = line("Close") {
        moveTo(6f, 6f); lineTo(18f, 18f)
        moveTo(18f, 6f); lineTo(6f, 18f)
    }

    val Delete: ImageVector = line("Delete") {
        moveTo(4f, 7f); lineTo(20f, 7f)
        moveTo(9f, 7f); lineTo(9f, 4.5f); lineTo(15f, 4.5f); lineTo(15f, 7f)
        moveTo(6.5f, 7f); lineTo(7.4f, 20f); lineTo(16.6f, 20f); lineTo(17.5f, 7f)
        moveTo(10f, 11f); lineTo(10f, 16.5f)
        moveTo(14f, 11f); lineTo(14f, 16.5f)
    }

    val Search: ImageVector = line("Search") {
        circle(10.5f, 10.5f, 5.5f)
        moveTo(14.8f, 14.8f); lineTo(20f, 20f)
    }

    /** «Сканер»: рамка видоискателя с угловыми засечками (порт scan=QrCodeScanner). */
    val Scan: ImageVector = line("Scan") {
        moveTo(4f, 8f); lineTo(4f, 4f); lineTo(8f, 4f)
        moveTo(16f, 4f); lineTo(20f, 4f); lineTo(20f, 8f)
        moveTo(20f, 16f); lineTo(20f, 20f); lineTo(16f, 20f)
        moveTo(8f, 20f); lineTo(4f, 20f); lineTo(4f, 16f)
        moveTo(7.5f, 12f); lineTo(16.5f, 12f)
    }

    /** «Дневник»: столбики гистограммы (калории дня). */
    val Diary: ImageVector = line("Diary") {
        moveTo(4.5f, 20f); lineTo(19.5f, 20f)
        moveTo(7f, 20f); lineTo(7f, 13f)
        moveTo(12f, 20f); lineTo(12f, 6.5f)
        moveTo(17f, 20f); lineTo(17f, 10f)
    }

    val Profile: ImageVector = line("Profile") {
        circle(12f, 8f, 3.5f)
        moveTo(4.5f, 20.5f)
        curveTo(5.5f, 16.5f, 8.4f, 14f, 12f, 14f)
        curveTo(15.6f, 14f, 18.5f, 16.5f, 19.5f, 20.5f)
    }

    /** «Настройки»: шестерня (круг + 6 зубцов). */
    val Settings: ImageVector = line("Settings") {
        circle(12f, 12f, 3.4f)
        moveTo(12f, 3.5f); lineTo(12f, 6f)
        moveTo(12f, 18f); lineTo(12f, 20.5f)
        moveTo(3.5f, 12f); lineTo(6f, 12f)
        moveTo(18f, 12f); lineTo(20.5f, 12f)
        moveTo(6f, 6f); lineTo(7.8f, 7.8f)
        moveTo(16.2f, 16.2f); lineTo(18f, 18f)
        moveTo(18f, 6f); lineTo(16.2f, 7.8f)
        moveTo(7.8f, 16.2f); lineTo(6f, 18f)
    }

    val Info: ImageVector = line("Info") {
        circle(12f, 12f, 8.5f)
        moveTo(12f, 11f); lineTo(12f, 16.5f)
        moveTo(12f, 7.6f); lineTo(12f, 7.8f)
    }

    val Warning: ImageVector = line("Warning") {
        moveTo(12f, 4f); lineTo(21f, 19.5f); lineTo(3f, 19.5f); lineTo(12f, 4f)
        close()
        moveTo(12f, 10f); lineTo(12f, 14.5f)
        moveTo(12f, 17f); lineTo(12f, 17.2f)
    }

    /** «Ассистент»: морда робота с антенной (таб Ассистента, UI-DOC §3.0 smart_toy). */
    val Assistant: ImageVector = line("Assistant") {
        moveTo(8f, 8f); lineTo(16f, 8f)
        curveTo(17.7f, 8f, 19f, 9.3f, 19f, 11f)
        lineTo(19f, 15f)
        curveTo(19f, 16.7f, 17.7f, 18f, 16f, 18f)
        lineTo(8f, 18f)
        curveTo(6.3f, 18f, 5f, 16.7f, 5f, 15f)
        lineTo(5f, 11f)
        curveTo(5f, 9.3f, 6.3f, 8f, 8f, 8f)
        close()
        moveTo(12f, 8f); lineTo(12f, 5.4f)
        circle(12f, 4.4f, 1.0f)
        moveTo(9.3f, 12.4f); lineTo(9.3f, 12.6f)
        moveTo(14.7f, 12.4f); lineTo(14.7f, 12.6f)
        moveTo(9.5f, 15.5f); lineTo(14.5f, 15.5f)
    }
}
