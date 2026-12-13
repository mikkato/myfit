plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    // Namespace обязан быть уникальным (manifest-merge :app ломается на дубле с
    // :core:reports — правка родителя после EMU-приёмки). Кодовый пакет экрана —
    // ru.myfit.reports.ui.
    namespace = "ru.myfit.reports.ui"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 31
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Публичные сигнатуры экрана (ReportSpec/ReportSummary/StoredReport/
    // SectionProgress) — типы ядра: :app обязан видеть их транзитивно (api).
    api(project(":core:reports"))
    // ДеньBoundary-ключи суток (через ReportRange) + палитра (bannerWarn роли).
    api(project(":core:model"))
    // Движок за родителем; зависимость держим по контракту Волны 2 (§9) —
    // типы ChatEngine не просачиваются в публичные сигнатуры экрана.
    implementation(project(":core:inference"))
    // Токены/глифы/стекло: LocalMfPalette, MfText, MfSpace, MfSize, MfRadius,
    // MfGlyph, glassCard (доктрина UI §1.8).
    implementation(project(":core:ui"))

    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    debugImplementation(libs.compose.ui.tooling)
}
