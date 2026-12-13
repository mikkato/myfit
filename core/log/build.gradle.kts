plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ru.myfit.log"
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
    // Fan-out журнала inference-контура: MfDebugLog.init навешивается на
    // MfLog.sink (цепочкой, предыдущий приёмник сохраняется) — сборку
    // :core:inference не правим.
    implementation(project(":core:inference"))

    testImplementation(libs.junit)
}
