plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "ru.myfit.catalog"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 31
    }

    sourceSets["test"].resources.srcDir("$rootDir/tests")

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
    implementation(project(":core:data"))
    // SqlGateway — общая узкая абстракция SQL (production MyFitDb / host sqlite-jdbc).
    implementation(project(":core:nutrition"))
    // G1 (М5-3, ТЗ §5.4): LabelVisionClient — vision-эндпоинт пользователя
    // (EndpointConfig/capabilities.vision/RemoteChatClient — тот же путь,
    // что vision-этап ConnectionProbe).
    implementation(project(":core:inference"))
    // M2: GtinNormalizer вызывает порт MarkingCodeParser (parseMarkingCode /
    // gtinChecksumOk, ТЗ §5.2 «ЧЗ через порт MarkingCodeParser из п.1»).
    // Парсер — чистый Kotlin без Android/zxing-импортов, host-тесты его не грузят.
    implementation(project(":feature:scanner"))

    // org.json — платформы Android в рантайме; compileOnly чтобы не дублировать
    // классы, testImplementation — хост-тестам парсеров.
    compileOnly(libs.json)
    testImplementation(libs.json)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)

    // M2 UI (ProductImage/оверлеи каскада): ImageBitmap + Material3 + токены core/ui.
    implementation(project(":core:ui"))
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)

    testImplementation(libs.junit)
    // М5-3: LabelVisionClientTest — runTest на фейковом LabelVisionTransport.
    testImplementation(libs.kotlinx.coroutines.test)
    // Host-тесты каскада/дампа гоняют реальный SQL поверх MyFitSchemaV01 (М1-паттерн).
    testImplementation(libs.sqlite.jdbc)
}
