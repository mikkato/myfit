package ru.myfit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File

/**
 * Фото профиля (настройки моделей не трогает; ТЗ §9.1.2 — аватар): хранится
 * PNG-ом в приватной директорции приложения (filesDir/avatar.png), скачанное
 * из камеры/файла через стандартные диалоги (TakePicture / GetContent).
 *
 * Никаких сетевых вызовов и внешних зависимостей: декод [ImageDecoder]
 * (minSdk 31 — применяет EXIF-поворот сам), даунскейл до [MAX_DIM] px,
 * перезапись через временный файл (полупустой файл после убийства процесса
 * не может пережить загрузку).
 */
object AvatarStore {

    /** Максимальный габарит хранимого аватара, px (экрану хватает с запасом). */
    const val MAX_DIM = 512

    private fun avatarFile(context: Context) = File(context.filesDir, "avatar.png")

    /** Временный файл камеры (отдаётся TakePicture через FileProvider). */
    fun newCameraTarget(context: Context): File =
        File(context.cacheDir, "images").apply { mkdirs() }
            .let { dir -> File(dir, "avatar_camera.jpg") }

    /**
     * Прочитать изображение из [uri] (содержимое читает вызывающий на IO),
     * ужать до [MAX_DIM] px и атомарно заменить аватар. Ошибку отдаёт наверх —
     * UI маппит в русскую строку (сырые исключения в UI не показываются).
     */
    fun setFromUri(context: Context, uri: Uri) {
        val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { dec, info, _ ->
            // Даунскейл на декоде: камера отдаёт десятки мегапикселей.
            val longest = maxOf(info.size.width, info.size.height)
            var s = 1
            while (longest / s > MAX_DIM) s *= 2
            if (s > 1) dec.setTargetSampleSize(s)
            dec.setMutableRequired(false)
        }
        // Декодер может вернуть HARDWARE-конфиг — compress() на нём не работает.
        val soft = if (decoded.config == Bitmap.Config.HARDWARE) {
            decoded.copy(Bitmap.Config.ARGB_8888, false).also { decoded.recycle() }
        } else {
            decoded
        }
        // Точная подгонка после степени-двойного сэмплирования.
        val longest = maxOf(soft.width, soft.height)
        val finalBmp = if (longest > MAX_DIM) {
            val f = MAX_DIM.toFloat() / longest
            Bitmap.createScaledBitmap(soft, (soft.width * f).toInt().coerceAtLeast(1), (soft.height * f).toInt().coerceAtLeast(1), true)
                .also { if (it !== soft) soft.recycle() }
        } else {
            soft
        }
        val dst = avatarFile(context)
        val tmp = File(dst.parentFile, "avatar.png.tmp")
        try {
            tmp.outputStream().use { out ->
                check(finalBmp.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG compress failed" }
            }
            if (!tmp.renameTo(dst)) {
                dst.delete()
                check(tmp.renameTo(dst)) { "avatar replace failed" }
            }
        } finally {
            tmp.delete()
            finalBmp.recycle()
        }
    }

    /** Хранёное фото или null (битмап грузит вызывающий на IO). */
    fun load(context: Context): Bitmap? =
        avatarFile(context).takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) }

    /** Убрать фото (аватар вернётся к глифу). */
    fun clear(context: Context) {
        avatarFile(context).delete()
    }
}
