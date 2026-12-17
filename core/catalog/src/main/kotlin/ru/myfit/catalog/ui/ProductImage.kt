package ru.myfit.catalog.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ru.myfit.catalog.PopArtIcon
import ru.myfit.catalog.ProductCategories
import ru.myfit.ui.MfRadius

/**
 * ProductImage (UI-док §8.1/§2.12, ред. владельца 13.12): три линии, никогда
 * не пустой слот —
 *  1) скачанное фото (files/product_img/<gtin>.jpg — кэш даёт вызывающий bitmap);
 *  2) растровый тайл категории `cat_<категория>` (пиксель-арт пак художника;
 *     имя резолвится от хоста getIdentifier — core не знает R app);
 *  3) PopArtIcon-генератор (нет категории) → буква названия (последняя линия).
 * Детерминизм: один gtin/имя → одна картинка (сид gtin→имя, ТЗ §5.3.x).
 */
@Composable
fun ProductImage(
    gtin: String?,
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    category: String? = ProductCategories.guess(name),
    photoBitmap: androidx.compose.ui.graphics.ImageBitmap? = null,
) {
    val density = LocalDensity.current
    val px = remember(density, size) { with(density) { size.roundToPx() } }
    val shape = RoundedCornerShape(MfRadius.sm)
    // Поправка 17.12: Box применяет .size(size) — раньше параметр size не
    // участвовал в модифайере, и в Row-выдаче картинка растягивалась на
    // всё доступное место («гигантские картинки» в поиске).
    Box(
        modifier = modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        when {
            photoBitmap != null -> Image(
                bitmap = photoBitmap,
                contentDescription = "Фото товара",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            category != null -> {
                val ctx = LocalContext.current
                // Резолвинг тайла художника от хоста (core не зависит от R app).
                val resId = remember(category) {
                    ctx.resources.getIdentifier(
                        ProductCategories.resName(category), "drawable", ctx.packageName,
                    )
                }
                if (resId != 0) {
                    Image(
                        painter = androidx.compose.ui.res.painterResource(resId),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    GeneratedStub(gtin, name, px)
                }
            }
            else -> GeneratedStub(gtin, name, px)
        }
        // Буква — последняя линия: GeneratedStub рисует генератор, если сид
        // пустой (ни gtin, ни имени) — покажем букву/заглушку темы.
    }
}

@Composable
private fun GeneratedStub(gtin: String?, name: String, px: Int) {
    if (gtin.isNullOrBlank() && name.isBlank()) {
        // Третье состояние: ни кода, ни имени — буква невозможна, пустая плитка тона.
        Box(Modifier.fillMaxSize())
        return
    }
    // Генератор-фелбэк для НЕИЗВЕСТНЫХ категорий (пиксель-арт тайл уже выбран
    // выше в ProductImage для распознанных).
    val bmp = remember(gtin, name, px) {
        PopArtIcon.render(PopArtIcon.seedFor(gtin, name), px)
    }
    Image(
        bitmap = bmp,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
    )
}

/** Плитка с первой буквой (третье состояние док-спеки: нет фото и категории). */
@Composable
fun LetterTile(name: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(
        // Аудит-рой 17.12: параметр size обязан применяться (тот же класс бага,
        // что в ProductImage) — иначе плитка схлопывается до буквы.
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(MfRadius.sm))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
