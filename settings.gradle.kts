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
        // Зеркало Maven Central от Google: у repo.maven.apache.org жёсткий per-IP лимит
        // на скачивание больших jar-ов Robolectric (HTTP 429, retry-after ~сутки;
        // см. central.sonatype.org/faq/429-error). Зеркало отдаёт те же артефакты.
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
            content {
                includeGroupByRegex("org\\.robolectric.*")
            }
        }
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