import kotlinx.kover.gradle.plugin.dsl.AggregationType
import kotlinx.kover.gradle.plugin.dsl.CoverageUnit

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kover)
}

android {
    namespace = "dev.reader.ai.llama"
    compileSdk = 35
    // Версия NDK закреплена как в Dockerfile — детерминированная нативная сборка.
    ndkVersion = "27.0.12077973"

    defaultConfig {
        minSdk = 26
        // Нативный слой llama.cpp: только реальные устройства (arm64) и эмуляторы (x86_64).
        // Модуль подключается только во флейвор full — в lite-сборке нативки нет вовсе.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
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
    implementation(project(":ai:api"))
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

// Гейт покрытия: минимумы — ratchet после UI-тестов (этап 9.6), повышаем по мере роста тестов.
kover {
    reports {
        verify {
            rule("Минимальное покрытие строк") {
                bound {
                    coverageUnits = CoverageUnit.LINE
                    aggregationForGroup = AggregationType.COVERED_PERCENTAGE
                    minValue = 91
                }
            }
        }
    }
}
