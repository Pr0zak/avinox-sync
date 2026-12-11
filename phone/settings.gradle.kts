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
        // libadb-android and its SPAKE2 dependency are published on JitPack.
        maven("https://jitpack.io")
    }
}

rootProject.name = "AvinoxSync"
include(":app")
