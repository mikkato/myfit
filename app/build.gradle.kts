import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    lint {
        // local.properties — машинный файл с путём SDK; PropertyEscape срабатывает
        // на любой вариант записи и к коду отношения не имеет (паттерн донора).
        disable += "PropertyEscape"
    }

    // Gradle НЕ читает local.properties через findProperty (это AGP-файл про SDK) —
    // читаем напрямую (правка 13.12: clientId лежал в local.properties, BuildConfig
    // получал "", панель «Синхронизация» была заблокирована).
    val localProps = Properties().apply {
        val f = rootProject.file("local.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    fun mfProp(key: String): String? =
        (project.findProperty(key) as String?) ?: localProps.getProperty(key)

    // ABI-фильтр общий arm64-v8a (ТЗ §2.2); эмулятор x86_64 — через -PmfAbis.
    val requestedAbis = mfProp("mfAbis")
        ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }

    namespace = "ru.myfit"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "ru.myfit"
        minSdk = 31
        targetSdk = 36
        versionCode = 12
        versionName = "0.2.10"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += requestedAbis ?: listOf("arm64-v8a") }
        // OAuth-клиент Yandex.Disk (SYNC-DESIGN S-4/S-14): id из local.properties,
        // в репозиторий не попадает; "" = «клиент не настроен» (панель блокирует вход).
        buildConfigField(
            "String", "YANDEX_CLIENT_ID",
            "\"" + (mfProp("myfit.yandex.clientId") ?: "") + "\"",
        )
        // Ручной код OAuth — ОТЛАДОЧНЫЙ путь (эмулятор без myfit://): читается
        // из local.properties, но release переопределяет на false ниже.
        buildConfigField(
            "String", "YANDEX_MANUAL_CODE",
            "\"" + (mfProp("myfit.yandex.manualCode") ?: "false") + "\"",
        )
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            ndk { abiFilters += requestedAbis ?: listOf("arm64-v8a") }
            // Ручной код OAuth — debug-only: релиз всегда ходит через myfit://.
            buildConfigField("String", "YANDEX_MANUAL_CODE", "\"false\"")
            // Релизная подпись: ключ вне репозитория (GitHubKeys/myfit на Диске),
            // путь и пароль — в local.properties (gitignore). Нет ключа — release
            // без подписи (CI-сборка остаётся возможной).
            val ksPath = mfProp("myfit.keystore.path")
            val ksPass = mfProp("myfit.keystore.password")
            if (!ksPath.isNullOrBlank() && !ksPass.isNullOrBlank()) {
                signingConfigs.create("release") {
                    storeFile = rootProject.file(ksPath)
                    storePassword = ksPass
                    keyAlias = "myfit"
                    keyPassword = ksPass
                }
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // BuildConfig нужен экрану «О программе»: версия видна пользователю.
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:nutrition"))
    implementation(project(":core:charts"))
    implementation(project(":core:reports"))
    implementation(project(":core:sync"))
    implementation(project(":core:health-huawei"))
    implementation(project(":core:ui"))
    implementation(project(":core:catalog"))
    implementation(project(":core:health"))
    implementation(project(":core:mcp"))
    implementation(project(":core:inference"))
    implementation(project(":core:log"))
    implementation(project(":core:update"))
    implementation(project(":feature:diary"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:scanner"))
    implementation(project(":feature:ai-chat"))
    implementation(project(":feature:reports"))
    // M3: health-компаньоны (напоминания доставляются WorkManager, ТЗ §4.15).
    implementation(libs.androidx.work.runtime)

    // :core:health/:core:mcp/:core:inference и :feature:ai-chat
    // подключатся к app по мере наполнения (M3–M5, ТЗ §12).

    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
