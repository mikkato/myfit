package ru.myfit.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfConfirm
import ru.myfit.ui.MfIcon
import ru.myfit.ui.MfGlyph
import ru.myfit.ui.MfRadius
import ru.myfit.ui.MfSize
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import ru.myfit.ui.glassCard

/**
 * Строка списка «Мои товары» — view-модель экрана (чистый composable, без
 * зависимости от :core:data; проводку репозитория делает :app).
 * [hasOverride] — товар перекрывает справочный по тому же gtin (ТЗ §8.2);
 * [pushPending] — off_push_status = 'pending' (пуш в OFF — M5).
 */
data class MyProductRowUi(
    val id: Long,
    val name: String,
    val kcal100g: Double,
    val brand: String? = null,
    val hasOverride: Boolean = false,
    val pushPending: Boolean = false,
)

/**
 * «Мои товары» (ТЗ §9.1.5/§8.2, UI-DOC §8.5, Настройки → Данные): список
 * user_products с поиском по имени, кнопка «+» (новая карточка — существующая
 * ManualProductForm из :core:catalog, оверлей открывает :app), тап — правка,
 * «Копировать», «Удалить» с MfConfirm, бейджи «override» и «не отправлен».
 * Пустое состояние — по доктрине §5.2.
 */
@Composable
fun MyProductsScreen(
    items: List<MyProductRowUi>,
    query: String,
    onQueryChange: (String) -> Unit,
    onAdd: () -> Unit,
    onEdit: (MyProductRowUi) -> Unit,
    onCopy: (MyProductRowUi) -> Unit,
    onDelete: (MyProductRowUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    var pendingDelete by remember { mutableStateOf<MyProductRowUi?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = MfSpace.s4),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = MfSpace.s3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("Поиск по названию", style = MfText.bodyMedium) },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MfSize.inputHit),
            )
            Spacer(Modifier.width(MfSpace.s2))
            // «+» — новая карточка (onAdd открывает ручную форму, :app).
            TextButton(
                onClick = onAdd,
                modifier = Modifier.heightIn(min = MfSize.btnHit),
            ) {
                MfGlyph(
                    glyph = MfGlyph.plus,
                    desc = "Добавить товар",
                    size = MfIcon.bar,
                    tint = Color(palette.primary),
                )
            }
        }

        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MfSpace.s10),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // Пустое состояние — ui2_plate (та же тарелка, что «Мои
                    // товары» в Настройках), глушёный акцент §1.8.
                    MfGlyph(
                        glyph = MfGlyph.plate,
                        desc = "",
                        size = MfIcon.heroEmpty,
                        tint = Color(palette.primary).copy(alpha = 0.6f),
                    )
                    Spacer(Modifier.height(MfSpace.s3))
                    Text(
                        if (query.isBlank()) {
                            "Своих товаров пока нет. Добавьте первый — он будет важнее справочных данных."
                        } else {
                            "Ничего не найдено."
                        },
                        style = MfText.bodyMedium,
                        color = Color(palette.onSurfaceVariant),
                    )
                }
            }
        } else {
            Text(
                "${items.size} товар(ов)",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
            Spacer(Modifier.height(MfSpace.s1))
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(items, key = { it.id }) { row ->
                    MyProductRow(
                        row = row,
                        onClick = { onEdit(row) },
                        onCopy = { onCopy(row) },
                        onDelete = { pendingDelete = row },
                    )
                }
            }
        }
    }

    pendingDelete?.let { row ->
        MfConfirm(
            title = "Удалить товар?",
            message = "«${row.name}» будет удалён. Если он перекрывал справочный " +
                "товар с тем же кодом, вернутся справочные данные.",
            confirmLabel = "Удалить",
            onConfirm = {
                onDelete(row)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun MyProductRow(
    row: MyProductRowUi,
    onClick: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val palette = LocalMfPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = MfSpace.s1)
            // §1.8 «стекло»: строка товара на стеклянной подложке, воздух s4.
            .glassCard()
            .heightIn(min = MfSize.rowListMin)
            .clickable(onClick = onClick)
            .padding(horizontal = MfSpace.s4, vertical = MfSpace.s2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                row.name,
                style = MfText.titleSmall,
                color = Color(palette.onSurface),
                maxLines = 1,
            )
            Text(
                buildString {
                    append(row.kcal100g.toInt())
                    append(" ккал/100 г")
                    row.brand?.takeIf { it.isNotBlank() }?.let {
                        append(" · ")
                        append(it)
                    }
                },
                style = MfText.numberSmall,
                color = Color(palette.onSurfaceVariant),
            )
            if (row.hasOverride || row.pushPending) {
                Row(horizontalArrangement = Arrangement.spacedBy(MfSpace.s1)) {
                    if (row.hasOverride) {
                        Badge("override", palette.secondaryContainer, palette.onSecondaryContainer)
                    }
                    if (row.pushPending) {
                        Badge("не отправлен", palette.warnContainer, palette.onWarnContainer)
                    }
                }
            }
        }
        TextButton(onClick = onCopy, modifier = Modifier.heightIn(min = MfSize.btnHit)) {
            Text("Копировать", style = MfText.labelLarge)
        }
        // Кнопка «Удалить» — текстовая (как «Копировать»): корзины в паке
        // ui2_* нет, Material-вектор из интерфейса убран совсем.
        TextButton(
            onClick = onDelete,
            modifier = Modifier.heightIn(min = MfSize.btnHit),
        ) {
            Text("Удалить", style = MfText.labelLarge, color = Color(palette.onSurfaceVariant))
        }
    }
}

/** Бейдж источника (UI-DOC §1.4: badgeH + shapeXs + labelInline). */
@Composable
private fun Badge(text: String, containerArgb: Int, onContainerArgb: Int) {
    Box(
        modifier = Modifier
            .height(MfSize.badgeH)
            .background(Color(containerArgb), MfRadius.shapeXs)
            .padding(horizontal = MfSpace.s1),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MfText.labelInline,
            color = Color(onContainerArgb),
        )
    }
}