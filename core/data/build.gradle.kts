plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ru.myfit.data"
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
    implementation(project(":core:model"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    // Хост-тесты схемы на реальном SQLite (ТЗ §11.1: sqlite-jdbc — только тесты).
    testImplementation(libs.sqlite.jdbc)
    // org.json — платформы Android в рантайме (анкета typical_meals, §4.8 v1.2);
    // compileOnly чтобы не дублировать классы (паттерн :core:catalog),
    // testImplementation — хост-тестам.
    compileOnly(libs.json)
    testImplementation(libs.json)
}
