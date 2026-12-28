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

rootProject.name = "receptor"
include(":core", ":shell", ":server", ":androidkit", ":uikit", ":shellkit", ":broker", ":runtime", ":sandbox")
include(":modules:screen")
include(":modules:pin")
include(":modules:sms")
include(":modules:places")
