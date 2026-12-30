pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // PdfiumAndroid (bookio:pdf) публикуется на JitPack.
        maven("https://jitpack.io") {
            content { includeGroup("com.github.barteksc") }
        }
    }
}

rootProject.name = "reader"

include(
    ":app",
    ":core:designsystem",
    ":core:domain",
    ":core:data",
    ":feature:library",
    ":feature:reader",
    ":feature:catalog",
    ":feature:assistant",
    ":bookio:api",
    ":bookio:epub",
    ":bookio:fb2",
    ":bookio:pdf",
    ":bookio:djvu",
    ":ai:api",
    ":ai:local-llama",
)