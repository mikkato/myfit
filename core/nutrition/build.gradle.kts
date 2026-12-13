plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ru.myfit.nutrition"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 31
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Чистые доменные типы (ТЗ §3.3: чистые функции вынесены в :core:model для JVM-тестирования).
    api(project(":core:model"))
    // Схема V01 для host-теста репозитория на sqlite-jdbc (production-путь БД — в AppContainer).
    implementation(project(":core:data"))

    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    // DiaryRepoTest гоняет реальный SQL на sqlite-jdbc поверх MyFitSchemaV01 (М1-паттерн донора).
    testImplementation(libs.sqlite.jdbc)
}
