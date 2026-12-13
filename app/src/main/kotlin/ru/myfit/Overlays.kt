package ru.myfit

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.mapSaver

/**
 * Флаги полноэкранных оверлеев (ТЗ §15; образец scannerOpen из MainScreen.donor):
 * переживают конфигурационные изменения через Saver, навигационной библиотеки нет.
 * Значения sheet'ов — ссылки на товар/запись; в M1 строковый идентификатор
 * (product_ref), типизация подтянется вместе с карточкой товара на M2.
 */
@Stable
class Overlays {
    var scannerOpen by mutableStateOf(false)
    var productSheet by mutableStateOf<String?>(null)
    var gramsSheet by mutableStateOf<String?>(null)
    // M2: подбор товара (CatalogLookup-оверлей) и ручная карточка из MISS-оффера.
    var lookupOpen by mutableStateOf(false)
    var manualOpen by mutableStateOf(false)

    companion object {
        val Saver: Saver<Overlays, Any> = mapSaver(
            save = {
                mapOf(
                    "scannerOpen" to it.scannerOpen,
                    "productSheet" to it.productSheet,
                    "gramsSheet" to it.gramsSheet,
                    "lookupOpen" to it.lookupOpen,
                    "manualOpen" to it.manualOpen,
                )
            },
            restore = {
                Overlays().apply {
                    scannerOpen = it["scannerOpen"] as? Boolean ?: false
                    productSheet = it["productSheet"] as? String
                    gramsSheet = it["gramsSheet"] as? String
                    lookupOpen = it["lookupOpen"] as? Boolean ?: false
                    manualOpen = it["manualOpen"] as? Boolean ?: false
                }
            },
        )
    }
}
