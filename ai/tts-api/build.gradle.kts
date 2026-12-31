plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kover)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(libs.junit)
}

// Гейт покрытия не задаётся: модуль — порты синтеза речи (интерфейсы),
// исполняемых строк кода практически нет.
