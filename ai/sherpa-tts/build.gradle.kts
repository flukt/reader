plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kover)
}

android {
    namespace = "dev.reader.ai.sherpa"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        // Готовые .so sherpa-onnx из релиза v2.0.4: только реальные устройства (arm64)
        // и эмуляторы (x86_64) — как у ai:local-llama. Модуль подключается только
        // во флейвор full; в lite-сборке нативки нет вовсе.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":ai:tts-api"))

    testImplementation(libs.junit)
}
