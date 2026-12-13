package ru.myfit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.myfit.catalog.MissQueue
import ru.myfit.ui.LocalMfPalette
import ru.myfit.ui.MfSpace
import ru.myfit.ui.MfText
import java.text.DateFormat
import java.util.Date

/**
 * MISS-очередь «Незаполненные коды» (ТЗ §4.14/§5.3: Настройки → Данные): список
 * scan_miss_queue (filled=0), тап → ручная форма КБЖУ (escape hatch офлайн).
 * Минимальный экран M3-волны; CRUD-расширение — «Мои товары» M3 далее.
 */
@Composable
fun MissQueueScreen(
    items: List<MissQueue.MissItem>,
    onPick: (MissQueue.MissItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMfPalette.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = MfSpace.s4),
    ) {
        if (items.isEmpty()) {
            Spacer(Modifier.height(MfSpace.s6))
            Text(
                "Незаполненных кодов нет — всё разобрано.",
                style = MfText.bodyMedium,
                color = Color(palette.onSurfaceVariant),
            )
        } else {
            Text(
                "Код не найден в базе — заполните КБЖУ вручную.",
                style = MfText.bodySmall,
                color = Color(palette.onSurfaceVariant),
            )
            Spacer(Modifier.height(MfSpace.s3))
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(items, key = { it.code }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(item) }
                            .padding(vertical = MfSpace.s3),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.code, style = MfText.numberTable)
                            Text(
                                "Отсканирован " +
                                    DateFormat.getDateInstance(DateFormat.SHORT)
                                        .format(Date(item.scannedAt)),
                                style = MfText.bodySmall,
                                color = Color(palette.onSurfaceVariant),
                            )
                        }
                        Text("Заполнить", style = MfText.labelLarge)
                    }
                }
            }
        }
    }
}
