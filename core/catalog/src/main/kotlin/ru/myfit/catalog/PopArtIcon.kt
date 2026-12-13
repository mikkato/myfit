package ru.myfit.catalog

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import ru.myfit.model.MfPopArtPalette
import java.io.File

/**
 * PopArtIcon-генератор (ТЗ §5.3.x п.2, ред. владельца 13.12): линия заглушек —
 *  1) растровые тайлы `cat_<категория>` для распознанных категорий (резолвит
 *     UI-слой по строковому имени [ProductCategories.resName], core не знает
 *     app-ресурсов);
 *  2) генератор здесь — для НЕИЗВЕСТНЫХ категорий/кодов без фото;
 *  3) буква — в UI (ProductImage).
 *
 * Чистое рисование на android.graphics; детерминизм по сид-хешу (один
 * код+имя → побитово одна картинка между запусками), без Random() и сети.
 * Стиль — трафарет Уорхола: 3 плоских цвета из [MfPopArtPalette], жирная
 * обводка, растровая точка-фон; без градиентов/теней.
 */
object PopArtIcon {

    /** Детерминированный сид: gtin если есть, иначе нормализованное название. */
    fun seedFor(gtin: String?, name: String): Int {
        val src = gtin?.takeIf { it.isNotBlank() } ?: name.trim().lowercase()
        var h = 0x811C9DC5.toInt() // FNV-1a 32
        for (ch in src) {
            h = h xor ch.code
            h *= 0x01000193
        }
        return h
    }

    /** Растровый рендер квадратной заглушки. Один (seed, sizePx) → те же пиксели. */
    fun renderBitmap(seed: Int, sizePx: Int): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val h = MfPopArtPalette.mix(seed)
        val palette = MfPopArtPalette.pick(seed, n = 3)
        canvas.drawColor(palette[0])

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        // Растровая точка-фон (сетка со сдвигом нечётных рядов).
        paint.color = palette[2]
        val step = sizePx / 8f
        val dot = sizePx / 32f
        var row = 0
        var y = step / 2f
        while (y < sizePx) {
            var x = if (row % 2 == 0) step / 2f else step
            while (x < sizePx) {
                canvas.drawCircle(x, y, dot, paint)
                x += step
            }
            y += step
            row++
        }

        val shape = (h ushr 7) and 3
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val r = sizePx * 0.30f
        val path = Path()
        fun traceShape() {
            when (shape) {
                0 -> canvas.drawCircle(cx, cy, r, paint)
                1 -> canvas.drawRoundRect(
                    RectF(cx - r, cy - r * 1.2f, cx + r, cy + r * 1.2f),
                    r * 0.4f, r * 0.4f, paint,
                )
                2 -> canvas.drawPath(path, paint)
                else -> canvas.drawRect(cx - r, cy - r, cx + r, cy + r, paint)
            }
        }
        if (shape == 2) {
            path.moveTo(cx, cy - r * 1.3f)
            path.lineTo(cx + r * 1.15f, cy + r)
            path.lineTo(cx - r * 1.15f, cy + r)
            path.close()
        }
        paint.style = Paint.Style.FILL
        paint.color = palette[1]
        traceShape()
        // Акцентная полоса (позиция из сида).
        paint.color = palette[2]
        val bandY = cy + r * (0.3f + 0.5f * ((h ushr 3) and 3) / 3f)
        canvas.drawRect(cx - r * 1.3f, bandY, cx + r * 1.3f, bandY + sizePx * 0.06f, paint)
        // Жирная обводка трафарета.
        paint.style = Paint.Style.STROKE
        paint.color = MfPopArtPalette.OUTLINE
        paint.strokeWidth = sizePx * 0.045f
        traceShape()
        return bmp
    }

    /** Compose-обёртка рендера (размер источника — сетка превью 56 dp × density). */
    fun render(seed: Int, sizePx: Int): ImageBitmap = renderBitmap(seed, sizePx).asImageBitmap()

    /** Стабильный хеш пикселей (тесты: одинаковый вход → побитовый идентитет). */
    fun hashPixels(seed: Int, sizePx: Int): Int {
        val px = IntArray(sizePx * sizePx)
        renderBitmap(seed, sizePx).getPixels(px, 0, sizePx, 0, 0, sizePx, sizePx)
        var hash = 0x811C9DC5.toInt()
        for (p in px) { hash = hash xor p; hash *= 0x01000193 }
        return hash
    }
}

/**
 * Файловый кэш превью (ТЗ §5.3.x п.1): files/product_img/<gtin>.jpg,
 * TTL как off_cache (30 дней). Декод — BitmapFactory c inSampleSize (Glide не
 * берём — никаких новых зависимостей в M2). Скачивание делает вызывающий
 * на IO-потоке, здесь только диск + декод + TTL-инвалидация.
 */
class ProductImageCache(private val context: Context) {

    private val dir: File = File(context.filesDir, "product_img").apply { mkdirs() }

    fun fileFor(code: String): File = File(dir, "$code.jpg")

    fun fresh(code: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val f = fileFor(code)
        return f.exists() && nowMs - f.lastModified() < OffCache.TTL_MS
    }

    /** Декод с даунсэмплингом до ≥reqPx по большей стороне (степень двойки). */
    fun decode(code: String, reqPx: Int): Bitmap? {
        val f = fileFor(code)
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqPx) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(f.absolutePath, opts)
    }

    /** TTL-чистка (из фоновой работы): протухшие превью — в remove. */
    fun evictExpired(nowMs: Long = System.currentTimeMillis()): Int {
        var removed = 0
        dir.listFiles()?.forEach { f ->
            if (nowMs - f.lastModified() >= OffCache.TTL_MS && f.delete()) removed++
        }
        return removed
    }
}
