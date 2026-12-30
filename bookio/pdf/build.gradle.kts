plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "dev.reader.bookio.pdf"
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
}

dependencies {
    implementation(project(":bookio:api"))
    // PdfiumAndroid (Apache 2.0, jitpack: com.github.barteksc:pdfium-android) —
    // рендеринг PDF через PdfiumCore. Подключается на этапе реализации PDF-рендеринга:
    // на JitPack артефакт собирается по запросу, а сейчас код рендера закомментирован.

    testImplementation(libs.junit)
}