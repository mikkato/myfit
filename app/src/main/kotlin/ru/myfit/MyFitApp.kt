package ru.myfit

import android.app.Application

/**
 * Точка входа (ТЗ §15): Application создаёт composition root [AppContainer]
 * лениво — первый доступ к контейнеру инициализирует БД/настройки, а не старт процесса.
 */
class MyFitApp : Application() {

    val container: AppContainer by lazy { AppContainer(this) }
}
