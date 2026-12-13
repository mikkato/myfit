plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ru.myfit.update"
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
    implementation(libs.kotlinx.coroutines.core)
    // org.json — платформы Android в рантайме; compileOnly чтобы не дублировать
    // классы (паттерн :core:catalog/:core:data), testImplementation — хост-тестам.
    compileOnly(libs.json)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.kotlinx.coroutines.test)
}
