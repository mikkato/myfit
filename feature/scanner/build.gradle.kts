plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "ru.myfit.scanner"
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
    implementation(project(":core:model"))
    implementation(project(":core:ui"))

    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)

    // M2 (ТЗ §12): порт ScannerScreen/CodeAnalyzer/MarkingCodeParser поверх этих
    // алиасов (CameraX без camera-video — ADR-003; zxing-cpp Apache-2.0, pinned).
    // В M1 модуль — каркас без KamerX-кода, зависимости подключаются на M2,
    // чтобы skeleton-сборка не тянула нативные AAR.

    testImplementation(libs.junit)
    debugImplementation(libs.compose.ui.tooling)
}
