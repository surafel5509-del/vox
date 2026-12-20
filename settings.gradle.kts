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

rootProject.name = "VoxMotionStudio"

include(":app")

include(":core:model")
include(":core:common")
include(":core:design")
include(":core:database")
include(":core:storage")
include(":core:media")
include(":core:rendering")
include(":core:export")
include(":core:network")
include(":core:data")

include(":feature:home")
include(":feature:projects")
include(":feature:editor")
include(":feature:studios")
include(":feature:templates")
include(":feature:assets")
include(":feature:export")
include(":feature:settings")
