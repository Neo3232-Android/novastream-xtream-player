pluginManagement {
    repositories {
        google()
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
rootProject.name = "NovaStream"
include(":app")
include(":core")
include(":data")
include(":ui")
include(":feature:catalog")
include(":feature:detail")
include(":feature:player")
include(":feature:sync")
include(":baselineprofile")
include(":macrobenchmark")
