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
    // Рендер PDF — на встроенном android.graphics.pdf.PdfRenderer (pdfium в AOSP, API 21+):
    // внешние зависимости не нужны. PdfiumAndroid (Apache 2.0) отклонён: старая библиотека,
    // требует jetifier и тянет ~6 МБ натива на ABI; зашифрованные PDF — осознанное ограничение.

    testImplementation(libs.junit)
}