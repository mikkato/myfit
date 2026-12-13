// Корневые алиасы плагинов (ТЗ §11.1: AGP 9.5.1, Kotlin 2.4.21).
// Модули включают нужные плагины через alias(...).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
