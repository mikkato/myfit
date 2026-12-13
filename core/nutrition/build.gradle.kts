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

// Golden-фикстуры (tests/golden) — на classpath host-тестов (тот же паттерн, что :core:catalog).
android {
    sourceSets["test"].resources.srcDir("$rootDir/tests")
}

dependencies {
    // Чистые доменные типы (ТЗ §3.3: чистые функции вынесены в :core:model для JVM-тестирования).
    api(project(":core:model"))
    // Схема V01 для host-теста репозитория на sqlite-jdbc (production-путь БД — в AppContainer).
    implementation(project(":core:data"))

    implementation(libs.kotlinx.coroutines.core)

    // org.json — платформы Android в рантайме; compileOnly чтобы не дублировать
    // классы (тот же паттерн, что в :core:catalog), testImplementation — хост-тестам.
    compileOnly(libs.json)
    testImplementation(libs.json)

    testImplementation(libs.junit)
    // DiaryRepoTest гоняет реальный SQL на sqlite-jdbc поверх MyFitSchemaV01 (М1-паттерн донора).
    testImplementation(libs.sqlite.jdbc)
}
