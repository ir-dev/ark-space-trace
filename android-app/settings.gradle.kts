// Ark Space Trace. Modules (docs/architecture.md):
//   :app                     Android app: screens, navigation, sensors, camera, 3D, storage
//   :orbit-core              pure Kotlin science: SGP4, time, frames, observer geometry, Sun, passes
//   :catalog                 pure Kotlin: GP/OMM + SATCAT adapters, normalized records, snapshots
//   :pose                    pure Kotlin: device orientation, declination, sky/camera projection
//   :sky                     pure Kotlin: sky positions, visibility states, chart geometry, labels
//   :learning                pure Kotlin: curriculum schema, validation, lab simulations
//   :tools:catalog-ingestion JVM job that downloads, validates and publishes catalogue snapshots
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

rootProject.name = "ark-space-trace"
include(":app", ":orbit-core", ":catalog", ":pose", ":sky", ":learning", ":tools:catalog-ingestion")
