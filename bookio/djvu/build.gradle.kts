plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "dev.reader.bookio.djvu"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        // TODO(реализация): externalNativeBuild + CMake для JNI-обёртки DjVuLibre (LGPL).
        //  ndkVersion и cmake будут подключены на этапе реализации нативного слоя.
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

    testImplementation(libs.junit)
}