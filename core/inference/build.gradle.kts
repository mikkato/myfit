plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "ru.myfit.inference"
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
    // SqlGateway (паттерн :core:nutrition) + SecretCipher (enc:v1:) из :core:data.
    implementation(project(":core:nutrition"))
    implementation(project(":core:data"))

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.json)

    testImplementation(libs.junit)
    // На JVM классы org.json из android.jar — заглушки; тесты работают с реальными.
    testImplementation(libs.json)
    // Репозитории гоняются на настоящем SQLite in-memory (паттерн DiaryRepoTest).
    testImplementation(libs.sqlite.jdbc)
    testImplementation(libs.kotlinx.coroutines.test)
}
