plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "dev.reader.bookio.djvu"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        // TODO(реализация): externalNativeBuild + CMake для JNI-обёртки DjVuLibre.
        //  ВНИМАНИЕ: DjVuLibre — GPL v2+ (не LGPL!), AGENTS.md п.5 его не разрешает;
        //  нативный слой отложен до решения в ADR (см. docs/REQUIREMENTS.md п.6).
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