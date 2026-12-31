import kotlinx.kover.gradle.plugin.dsl.AggregationType
import kotlinx.kover.gradle.plugin.dsl.CoverageUnit

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kover)
}

android {
    namespace = "dev.reader.feature.reader"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        // Юнит-тесты создают пустые android-объекты (Typeface()) вместо заглушек с исключением.
        unitTests.isReturnDefaultValues = true
        // Robolectric (Compose UI-тесты) требует слитые ресурсы и манифест.
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:designsystem"))
    implementation(project(":bookio:api"))
    implementation(project(":ai:api"))
    implementation(project(":ai:tts-api"))

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.core)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)

    // Robolectric + Compose UI-тесты (JVM, внутри Docker-гейта, без эмулятора).
    // Манифест с ComponentActivity для createComposeRule должен попасть в слитый
    // манифест варианта — поэтому debugImplementation (юнит-тесты debug-варианта
    // используют его слитый манифест); testImplementation не мерируется.
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
}

// Robolectric UI-тесты требуют манифест с ComponentActivity из debugImplementation;
// в release-варианте его нет и намеренно (не тащим тестовую активность в release-APK).
// Юнит-тесты release-варианта дублируют debug — пропускаем.
tasks.matching { it.name == "testReleaseUnitTest" }.configureEach { enabled = false }

// Гейт покрытия: минимумы — ratchet после UI-тестов (этап 9.6), повышаем по мере роста тестов.
kover {
    reports {
        verify {
            rule("Минимальное покрытие строк") {
                bound {
                    coverageUnits = CoverageUnit.LINE
                    aggregationForGroup = AggregationType.COVERED_PERCENTAGE
                    minValue = 82
                }
            }
        }
    }
}
