plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "ru.myfit.settings"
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
    api(project(":core:model"))
    implementation(project(":core:nutrition"))
    implementation(project(":core:charts"))
    implementation(project(":core:data"))
    implementation(project(":core:update"))
    implementation(project(":core:ui"))

    implementation(libs.androidx.core.ktx)
    // M3 «Импорт/экспорт» (BackupScreen): SAF-контракты CreateDocument/OpenDocument.
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    // org.json — платформы Android в рантайме (анкета typical_meals, §4.8 v1.2);
    // compileOnly чтобы не дублировать классы (паттерн :core:catalog),
    // testImplementation — хост-тестам.
    compileOnly(libs.json)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    debugImplementation(libs.compose.ui.tooling)
}
