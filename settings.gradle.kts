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

rootProject.name = "WhisperPlay"

include(
    ":app",
    ":core:settings",
    ":core:subtitle",
    ":core:audio",
    ":core:model",
    ":core:whisper",
    ":core:sensevoice",
    ":core:translator",
    ":core:worker",
    ":feature:library",
    ":feature:player",
)
