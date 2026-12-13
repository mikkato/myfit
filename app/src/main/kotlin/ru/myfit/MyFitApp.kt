package ru.myfit

import android.app.Application

/**
 * Точка входа (ТЗ §15): Application создаёт composition root [AppContainer]
 * лениво — первый доступ к контейнеру инициализирует БД/настройки, а не старт процесса.
 * M3: [AppContainer.boot] ставит companion-зависимости health, MCP-пресеты и
 * подъём FGS-сенсора по прежнему согласию (boot лениво инциализирует контейнер).
 */
class MyFitApp : Application() {

    val container: AppContainer by lazy {
        AppContainer(this).also { it.boot() }
    }
}
