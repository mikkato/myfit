package ru.myfit.inference

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * Генерация тестовой картинки vision-пробы на устройстве (ТЗ §7.2 п.6):
 * 400×200 px, белое поле, чёрная читаемая надпись «КБЖУ: 250 ккал» —
 * кириллица и цифры проверяются одновременно. PNG донорской 1×1 пробы
 * заменён: её «угадывал» даже дроп image_url (v1.1 C-10).
 *
 * ОТКЛОНЕНИЕ ОТ ДОНОРА: у донора vision-пробы не было вовсе — файл новый.
 * Canvas/android.graphics недоступен на host-JVM, поэтому генератор отделён от
 * спецификации и разбора ([VisionProbeSpec]), которые тестируются без Android;
 * класс здесь не должен попадать в host-тесты.
 */
object VisionProbeImage {

    /** JPEG (q90) тестовой картинки как data-URI для content[].image_url.url. */
    fun dataUrl(): String =
        VisionProbeSpec.DATA_URI_PREFIX + Base64.getEncoder().encodeToString(jpegBytes())

    /** Байты JPEG 400×200 с надписью [VisionProbeSpec.LABEL_TEXT]. */
    fun jpegBytes(): ByteArray {
        val bitmap = Bitmap.createBitmap(
            VisionProbeSpec.WIDTH_PX,
            VisionProbeSpec.HEIGHT_PX,
            Bitmap.Config.ARGB_8888,
        )
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint().apply {
                color = Color.BLACK
                isAntiAlias = true
                textSize = 56f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            // Центрирование по ширине/высоте: читаемость с запасом на любом vision-моделе.
            val text = VisionProbeSpec.LABEL_TEXT
            val bounds = android.graphics.Rect()
            paint.getTextBounds(text, 0, text.length, bounds)
            val x = (VisionProbeSpec.WIDTH_PX - bounds.width()) / 2f - bounds.left
            val y = (VisionProbeSpec.HEIGHT_PX + bounds.height()) / 2f - bounds.bottom
            canvas.drawText(text, x, y, paint)

            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            return out.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }
}
