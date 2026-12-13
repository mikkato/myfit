plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ru.myfit.health"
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
    api(project(":core:model"))
    implementation(project(":core:data"))

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    // M4-подготовка: напоминания mf_reminders доставляются WorkManager (ТЗ §4.15).
    implementation(libs.androidx.work.runtime)
    // org.json — платформы Android в рантайме; compileOnly чтобы не дублировать
    // в AAR (тот же паттерн, что :core:nutrition/:core:catalog).
    compileOnly(libs.json)
    // M4 (ТЗ §6.1): Health Connect-клиент (Tier hc, Pixel-ветка).
    implementation(libs.health.connect)
    // M4-fix: GDPR-ZIP Huawei Health бывает с паролем AES — zip4j (Apache-2.0).
    implementation(libs.zip4j)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.json)
    // Тесты AES-дампа пишут ZIP с паролем самим zip4j.
    testImplementation(libs.zip4j)
    // Host-тесты state-store/импортёра на реальном SQLite поверх MyFitSchemaV01
    // (паттерн :core:data SchemaV01Test / :core:nutrition DiaryRepoTest).
    testImplementation(libs.sqlite.jdbc)
}
