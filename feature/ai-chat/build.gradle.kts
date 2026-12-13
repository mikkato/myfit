plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "ru.myfit.aichat"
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
    // ChatContext (переехал из :core:inference по ТЗ §7.4): ChatMessage/UsageEstimate.
    implementation(project(":core:inference"))

    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    // org.json — платформы Android в рантайме (tool-описания/разбор карточек,
    // паттерн :core:data/:core:catalog); compileOnly чтобы не дублировать классы.
    compileOnly(libs.json)

    testImplementation(libs.junit)
    // Хост-тесты tool-цикла: реальный org.json и виртуальное время корутин.
    testImplementation(libs.json)
    testImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.compose.ui.tooling)
}
