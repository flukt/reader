plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kover)
}

android {
    namespace = "dev.reader.ai.llama"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        // TODO(реализация): externalNativeBuild (CMake + llama.cpp JNI).
        //  Модуль подключается только во флейвор full — в lite-сборке нативки нет вовсе.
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
    implementation(project(":ai:api"))
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}