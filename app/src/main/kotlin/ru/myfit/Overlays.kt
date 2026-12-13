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
    // M3 (§3.0 FROZEN): Профиль — не таб, а оверлей-«состояние таба» от аватара
    // TopAppBar; MISS-очередь — оверлей из Настройки → Данные (ТЗ §4.14).
    var profileOpen by mutableStateOf(false)
    var missQueueOpen by mutableStateOf(false)
    /** Код из MISS-очереди, для которого открыта ручная форма (markFilled после сохранения). */
    var missFillCode by mutableStateOf<String?>(null)
    // M3 «Данные» (ТЗ §9.1.5): «Мои товары» и «Резервная копия» — оверлеи из
    // Настроек; myProductsFormOpen/editProductId — форма создания/правки из «Мои товары».
    var myProductsOpen by mutableStateOf(false)
    var myProductsFormOpen by mutableStateOf(false)
    var editProductId by mutableStateOf<Long?>(null)
    var backupOpen by mutableStateOf(false)
    // M4-A: «Вес» (график/журнал), «Взвеситься» (диалог из Дневника и тапа
    // уведомления weigh_in), «Импорт из Huawei Health» (Настройки → Данные).
    var weightOpen by mutableStateOf(false)
    var weighInOpen by mutableStateOf(false)
    var huaweiImportOpen by mutableStateOf(false)

    companion object {
        val Saver: Saver<Overlays, Any> = mapSaver(
            save = {
                mapOf(
                    "scannerOpen" to it.scannerOpen,
                    "productSheet" to it.productSheet,
                    "gramsSheet" to it.gramsSheet,
                    "lookupOpen" to it.lookupOpen,
                    "manualOpen" to it.manualOpen,
                    "profileOpen" to it.profileOpen,
                    "missQueueOpen" to it.missQueueOpen,
                    "missFillCode" to it.missFillCode,
                    "myProductsOpen" to it.myProductsOpen,
                    "myProductsFormOpen" to it.myProductsFormOpen,
                    "editProductId" to it.editProductId,
                    "backupOpen" to it.backupOpen,
                    "weightOpen" to it.weightOpen,
                    "weighInOpen" to it.weighInOpen,
                    "huaweiImportOpen" to it.huaweiImportOpen,
                )
            },
            restore = {
                Overlays().apply {
                    scannerOpen = it["scannerOpen"] as? Boolean ?: false
                    productSheet = it["productSheet"] as? String
                    gramsSheet = it["gramsSheet"] as? String
                    lookupOpen = it["lookupOpen"] as? Boolean ?: false
                    manualOpen = it["manualOpen"] as? Boolean ?: false
                    profileOpen = it["profileOpen"] as? Boolean ?: false
                    missQueueOpen = it["missQueueOpen"] as? Boolean ?: false
                    missFillCode = it["missFillCode"] as? String
                    myProductsOpen = it["myProductsOpen"] as? Boolean ?: false
                    myProductsFormOpen = it["myProductsFormOpen"] as? Boolean ?: false
                    editProductId = (it["editProductId"] as? Number)?.toLong()
                    backupOpen = it["backupOpen"] as? Boolean ?: false
                    weightOpen = it["weightOpen"] as? Boolean ?: false
                    weighInOpen = it["weighInOpen"] as? Boolean ?: false
                    huaweiImportOpen = it["huaweiImportOpen"] as? Boolean ?: false
                }
            },
        )
    }
}
