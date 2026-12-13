plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ru.myfit.reports"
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
    // DayBoundary — замороженный ключ суток 04:00 (§2.2).
    implementation(project(":core:model"))
    // WeightTrend/BodyAssess (EMA-7, плато) — не дублируем формулы (§1.1/§1.3).
    implementation(project(":core:nutrition"))
    // WeightRepository (weight_log, profiles.goal_weight_kg) — только чтение (§1.6).
    implementation(project(":core:data"))
    // Генерация — ТОЛЬКО через ChatEngine (R-1): ChatRequest/EngineEvent/UsageEstimate.
    implementation(project(":core:inference"))

    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    // Хост-тесты collectors/репозитория гоняют реальный SQL поверх MyFitSchemaV01
    // (М1-паттерн донора SchemaV01Test: sqlite-jdbc — только тесты).
    testImplementation(libs.sqlite.jdbc)
}
