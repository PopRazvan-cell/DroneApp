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
        // Mirror Maven Central pentru artefactele Robolectric (runtime-ul Android este mare
        // și descărcarea directă din Maven Central este rate-limitată frecvent).
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
            content {
                includeGroup("org.robolectric")
            }
        }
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
