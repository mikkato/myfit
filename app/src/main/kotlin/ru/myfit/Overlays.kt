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
    /** Оверлей «Huawei Health» (кнопка тулбора левее «Настроек»): облако аккаунта. */
    var huaweiCloudOpen by mutableStateOf(false)
    /** Оверлей «Данные» (правка владельца 19.12): все данные + анализ ИИ. */
    var huaweiDataOpen by mutableStateOf(false)
    /** Вкладка оверлея «Данные» (0 шаги, 1 сон, 2 вес, 3 витальные). */
    var huaweiDataTab by mutableStateOf(0)
    // Графики динамики (CHARTS-DESIGN §5): оверлей «Динамика» из Настроек.
    var trendsOpen by mutableStateOf(false)
    /** Оверлей «Отчёты» (REPORTS-DESIGN §5.4; генеративные отчёты, волна 2). */
    var reportsOpen by mutableStateOf(false)
    /** Оверлей «Синхронизация» (SYNC-DESIGN S-12; Yandex.Disk, волна 1). */
    var syncOpen by mutableStateOf(false)
    /** Оверлей «Бюджет ИИ» (research token-budget 13.12; Настройки → ИИ-ассистент). */
    var aiBudgetOpen by mutableStateOf(false)
    // M5: «LLM-эндпоинты» (список) и форма настройки; endpointSetupId — id
    // правки, '' — создание нового, null — форма закрыта.
    var llmEndpointsOpen by mutableStateOf(false)
    var endpointSetupId by mutableStateOf<String?>(null)
    /** Оверлей «Логи» (отладочное логирование; Настройки → Данные). */
    var logsOpen by mutableStateOf(false)
    /** Оверлей «О программе» (Настройки): версии, обновление, система. */
    var aboutOpen by mutableStateOf(false)
    /** §5.4: полноэкранный «Фото этикетки» (камера) и черновик коррекции. */
    var labelCameraOpen by mutableStateOf(false)
    var labelDraft by mutableStateOf<ru.myfit.diary.LabelCorrectionDraft?>(null)
    /** «Состав по названию» (владелец 15.12): ИИ → ресурсы → ручной ввод. */
    var compositionOpen by mutableStateOf(false)
    // Поправки владельца 17.12: оверлеи «Дневной рацион» (список/правка/удаление
    // записей дня) и «ИИ-анализ рациона» (разбор от модели по профилю/целям).
    var rationOpen by mutableStateOf(false)
    var aiAnalysisOpen by mutableStateOf(false)
    // М4.7 «Обзор прошлых дней»: календарь выбора дня Дневника (диалог —
    // собственный back, в цепочке closeTopmost не участвует).
    var datePickerOpen by mutableStateOf(false)

    /** Открыт ли хоть один оверлей-экран (для глобального BackHandler). */
    fun anyScreenOpen(): Boolean =
        profileOpen || missQueueOpen || scannerOpen || lookupOpen || manualOpen ||
            myProductsOpen || myProductsFormOpen || backupOpen || weightOpen ||
            huaweiImportOpen || huaweiCloudOpen || huaweiDataOpen ||
            trendsOpen || reportsOpen || syncOpen ||
            aiBudgetOpen || llmEndpointsOpen || logsOpen || aboutOpen ||
            labelCameraOpen || labelDraft != null || compositionOpen ||
            rationOpen || aiAnalysisOpen

    /**
     * Глобальный «назад» (свайп/кнопка системы): закрыть верхний оверлей-экран —
     * цепочка приоритетов от самого вложенного к внешнему. Диалоги (WeighIn,
     * календарь) перехватывают back сами (своё окно), поэтому здесь только
     * полноэкранные оверлеи. true — что-то закрыли.
     */
    fun closeTopmostScreen(): Boolean {
        if (myProductsFormOpen) { myProductsFormOpen = false; return true }
        if (aiAnalysisOpen) { aiAnalysisOpen = false; return true }
        if (rationOpen) { rationOpen = false; return true }
        if (compositionOpen) { compositionOpen = false; return true }
        if (labelDraft != null) { labelDraft = null; return true }
        if (labelCameraOpen) { labelCameraOpen = false; return true }
        if (endpointSetupId != null) { endpointSetupId = null; return true }
        if (aboutOpen) { aboutOpen = false; return true }
        if (logsOpen) { logsOpen = false; return true }
        if (llmEndpointsOpen) { llmEndpointsOpen = false; return true }
        if (manualOpen) { manualOpen = false; missFillCode = null; return true }
        if (weighInOpen) { weighInOpen = false; return true }
        if (scannerOpen) { scannerOpen = false; return true }
        if (lookupOpen) { lookupOpen = false; return true }
        if (missQueueOpen) { missQueueOpen = false; return true }
        if (profileOpen) { profileOpen = false; return true }
        if (huaweiDataOpen) { huaweiDataOpen = false; return true }
        if (huaweiImportOpen) { huaweiImportOpen = false; return true }
        if (huaweiCloudOpen) { huaweiCloudOpen = false; return true }
        if (trendsOpen) { trendsOpen = false; return true }
        if (reportsOpen) { reportsOpen = false; return true }
        if (syncOpen) { syncOpen = false; return true }
        if (aiBudgetOpen) { aiBudgetOpen = false; return true }
        if (weightOpen) { weightOpen = false; return true }
        if (backupOpen) { backupOpen = false; return true }
        if (myProductsOpen) { myProductsOpen = false; return true }
        return false
    }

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
                    "huaweiCloudOpen" to it.huaweiCloudOpen,
                    "huaweiDataOpen" to it.huaweiDataOpen,
                    "huaweiDataTab" to it.huaweiDataTab,
                    "trendsOpen" to it.trendsOpen,
                    "reportsOpen" to it.reportsOpen,
                    "syncOpen" to it.syncOpen,
                    "aiBudgetOpen" to it.aiBudgetOpen,
                    "llmEndpointsOpen" to it.llmEndpointsOpen,
                    "endpointSetupId" to (it.endpointSetupId ?: ""),
                    "logsOpen" to it.logsOpen,
                    "aboutOpen" to it.aboutOpen,
                    "labelCameraOpen" to it.labelCameraOpen,
                    "compositionOpen" to it.compositionOpen,
                    "rationOpen" to it.rationOpen,
                    "aiAnalysisOpen" to it.aiAnalysisOpen,
                    "datePickerOpen" to it.datePickerOpen,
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
                    huaweiCloudOpen = it["huaweiCloudOpen"] as? Boolean ?: false
                    huaweiDataOpen = it["huaweiDataOpen"] as? Boolean ?: false
                    huaweiDataTab = (it["huaweiDataTab"] as? Number)?.toInt() ?: 0
                    trendsOpen = it["trendsOpen"] as? Boolean ?: false
                    reportsOpen = it["reportsOpen"] as? Boolean ?: false
                    syncOpen = it["syncOpen"] as? Boolean ?: false
                    aiBudgetOpen = it["aiBudgetOpen"] as? Boolean ?: false
                    llmEndpointsOpen = it["llmEndpointsOpen"] as? Boolean ?: false
                    endpointSetupId = (it["endpointSetupId"] as? String)?.takeIf { s -> s.isNotEmpty() }
                    logsOpen = it["logsOpen"] as? Boolean ?: false
                    aboutOpen = it["aboutOpen"] as? Boolean ?: false
                    labelCameraOpen = it["labelCameraOpen"] as? Boolean ?: false
                    compositionOpen = it["compositionOpen"] as? Boolean ?: false
                    rationOpen = it["rationOpen"] as? Boolean ?: false
                    aiAnalysisOpen = it["aiAnalysisOpen"] as? Boolean ?: false
                    datePickerOpen = it["datePickerOpen"] as? Boolean ?: false
                }
            },
        )
    }
}
