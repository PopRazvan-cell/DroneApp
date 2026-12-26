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

rootProject.name = "DroneApp"

include(":app")
include(":core:model")
include(":core:mission")
include(":core:data")
include(":drone:api")
include(":drone:sim")
include(":drone:dji")
