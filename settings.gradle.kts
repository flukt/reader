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
    ":feature:settings",
    ":bookio:api",
    ":bookio:epub",
    ":bookio:fb2",
    ":bookio:pdf",
    ":bookio:djvu",
    ":ai:api",
    ":ai:tts-api",
    ":ai:local-llama",
    ":ai:sherpa-tts",
)