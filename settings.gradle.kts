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

rootProject.name = "MosaicAndroid"
include(":app")
include(":poc:speech")
include(":core:model")
include(":core:database")
include(":core:data")
include(":core:settings")
include(":feature:fit")
include(":feature:photos")
include(":feature:training")
include(":feature:voice")
include(":feature:memory")
include(":personal")
