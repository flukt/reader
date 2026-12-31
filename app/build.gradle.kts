import java.util.Base64

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Подпись release: keystore из base64-переменной окружения READER_KEYSTORE_BASE64 (CI)
// или из файла -PreaderKeystoreFile=<путь> (локально). Пароль — READER_KEYSTORE_PASSWORD,
// алиас — READER_KEY_ALIAS (по умолчанию "reader"). Без них release собирается
// debug-подписью: sideload-тесты не ломаются, но для публикации нужен настоящий keystore.
val releaseKeystore: File? = run {
    val base64 = providers.environmentVariable("READER_KEYSTORE_BASE64").orNull
    if (base64 != null) {
        val decoded = layout.buildDirectory.file("keystore/reader-release.jks").get().asFile
        decoded.parentFile.mkdirs()
        decoded.writeBytes(Base64.getDecoder().decode(base64))
        decoded
    } else {
        providers.gradleProperty("readerKeystoreFile").orNull?.let(::File)?.takeIf { it.isFile }
    }
}

android {
    namespace = "dev.reader.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.reader.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.0.1"
    }

    // Флейворы ИИ: lite — лёгкая сборка без локальной нейросети,
    // full — с llama.cpp JNI (модуль ai:local-llama подключается только здесь).
    flavorDimensions += "ai"
    productFlavors {
        create("lite") {
            dimension = "ai"
            isDefault = true
        }
        create("full") {
            dimension = "ai"
        }
    }

    if (releaseKeystore != null) {
        signingConfigs {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("READER_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("READER_KEY_ALIAS") ?: "reader"
                keyPassword = System.getenv("READER_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (releaseKeystore != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    // Сужение ABI для APK «на железо»: ./gradlew assembleDebug -PreaderAbi=arm64-v8a
    // (значение — список через запятую). Без свойства сборка не меняется: universal APK.
    providers.gradleProperty("readerAbi").orNull?.let { abis ->
        splits {
            abi {
                isEnable = true
                reset()
                include(*abis.split(",").toTypedArray())
                isUniversalApk = false
            }
        }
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
}

// ---------- gomobile: сборка AAR из каталога catalog-go ----------
val goDir = rootProject.projectDir.resolve("catalog-go")
// Простой File (не Property) — путь стабилен на время конфигурации проекта.
val catalogAar = file("libs/reader-catalog.aar")

val gomobileBind = tasks.register("gomobileBind", Exec::class.java) {
    description = "Собирает AAR каталогов из catalog-go через gomobile bind"
    group = "build"
    workingDir = goDir
    inputs.dir(goDir)
    outputs.file(catalogAar)
    doFirst {
        val available = ProcessBuilder("sh", "-c", "command -v gomobile").start()
        check(available.waitFor() == 0) {
            "gomobile не найден в PATH. Установите Go и выполните: " +
                "go install golang.org/x/mobile/cmd/gomobile@latest && gomobile init — " +
                "либо собирайте через Docker: make docker-build"
        }
    }
    commandLine(
        "gomobile", "bind",
        "-target=android",
        "-androidapi=24",
        // Префикс Java-пакета: без него gobind сгенерирует пакет только по имени
        // Go-пакета («bind»). С префиксом — dev.reader.catalog.bind.Bind.
        "-javapkg=dev.reader.catalog",
        // 16 KB страницы памяти (Android 15+): внешний линкер должен выровнять
        // ELF-сегменты libgojni.so до 16384 байт (-z max-page-size). Без этого
        // система показывает предупреждение о несовместимости и на устройствах
        // со 16K-страницами dlopen не проходит.
        "-ldflags=-extldflags=-Wl,-z,max-page-size=16384",
        "-o=${catalogAar.absolutePath}",
        "./bind",
    )
}

// Все компиляции Kotlin (включая unit-тесты) требуют сгенерированный AAR.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    dependsOn(gomobileBind)
}

// Задачи AGP «collect<Variant>Dependencies» тоже читают AAR из libs/; без явной
// связи Gradle-валидация роняет release-сборку («uses output without declaring
// dependency»). Связываем по имени — класс задачи внутренний, по типу не поймать.
tasks.configureEach {
    if (name.startsWith("collect") && name.endsWith("Dependencies")) {
        dependsOn(gomobileBind)
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:domain"))
    implementation(project(":core:data"))
    implementation(project(":feature:library"))
    implementation(project(":feature:reader"))
    implementation(project(":feature:catalog"))
    implementation(project(":feature:assistant"))
    implementation(project(":feature:settings"))
    implementation(project(":bookio:api"))
    implementation(project(":bookio:epub"))
    implementation(project(":bookio:fb2"))
    implementation(project(":bookio:pdf"))
    implementation(project(":bookio:djvu"))
    implementation(project(":ai:api"))
    implementation(project(":ai:tts-api"))
    // Локальная нейросеть — только в флейворе full (требование лёгкости lite-сборки).
    // В Kotlin DSL flavor-конфигурации вызываются строкой.
    "fullImplementation"(project(":ai:local-llama"))
    // Локальный синтез речи sherpa-onnx — тоже только full (нативные .so + модель в assets).
    "fullImplementation"(project(":ai:sherpa-tts"))

    // AAR, генерируемый таском :app:gomobileBind из catalog-go.
    implementation(files(catalogAar))

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.core)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}