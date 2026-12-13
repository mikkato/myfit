plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ru.myfit.sync"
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

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.json)

    testImplementation(libs.junit)
    // На JVM классы org.json из android.jar — заглушки; тесты — реальные.
    testImplementation(libs.json)
    testImplementation(libs.kotlinx.coroutines.test)
}
