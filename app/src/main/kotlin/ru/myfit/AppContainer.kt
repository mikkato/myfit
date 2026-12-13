package ru.myfit

import android.app.Application
import ru.myfit.catalog.CatalogRepository
import ru.myfit.catalog.MissQueue
import ru.myfit.catalog.UserProductsRepo
import ru.myfit.data.MyFitDb
import ru.myfit.data.SettingsKv
import ru.myfit.nutrition.AndroidSqlGateway
import ru.myfit.nutrition.DiaryRepository
import ru.myfit.nutrition.NormsCalculator

/**
 * Ручная DI без Hilt/Koin (заморожено ТЗ §3.2, образец AgentApp донора):
 * один composition root с lazy-синглтонами. Секретов здесь нет — SecretCipher
 * дёргается per-request из слоёв, которым он нужен (M3/M5).
 */
class AppContainer(private val app: Application) {

    val db: MyFitDb by lazy { MyFitDb(app) }

    val settings: SettingsKv by lazy { SettingsKv(app) }

    val normsCalculator: NormsCalculator by lazy { NormsCalculator() }

    val diaryRepository: DiaryRepository by lazy {
        DiaryRepository(AndroidSqlGateway(db.writableDatabase))
    }

    // M2: каталог (каскад user_products→products→off_cache→OFF) + MISS-очередь.
    private val gateway by lazy { AndroidSqlGateway(db.writableDatabase) }

    val catalogRepository: CatalogRepository by lazy { CatalogRepository(gateway) }

    val missQueue: MissQueue by lazy { MissQueue(gateway) }

    val userProducts: UserProductsRepo by lazy { UserProductsRepo(gateway) }
}
