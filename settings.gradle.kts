pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
    }
}
rootProject.name = "materialious-native"

// Pure Kotlin/JVM modules first: they run on the workstation without an emulator.
include(
    ":core:network", ":core:feed", ":core:data", ":core:ui", ":playback:sabr", ":tools:sabr-probe",
    ":feature:player", ":feature:search", ":feature:channel", ":feature:playlists", ":feature:history", ":feature:watch", ":feature:settings",
    ":app",
)
