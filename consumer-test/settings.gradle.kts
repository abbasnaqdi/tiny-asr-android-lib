pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenLocal()
        google()
        mavenCentral()
        // JitPack: replace mavenLocal() with maven { url = uri("https://jitpack.io") } to consume the release
        // maven { url = uri("https://jitpack.io") }
    }
}
rootProject.name = "tinyasr-consumer"
include(":app")
