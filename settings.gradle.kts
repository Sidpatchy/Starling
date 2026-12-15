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

rootProject.name = "Starling"
include(":composeApp")
include(":androidApp")

val lxmfRoot = file(providers.gradleProperty("lxmfRsDir").getOrElse("vendor/LXMF-rs"))
val lxmfSdk = lxmfRoot.resolve("wrappers/kotlin-mobile")
check(lxmfSdk.resolve("build.gradle.kts").isFile) {
    "Initialize the LXMF SDK with git submodule update --init vendor/LXMF-rs or set -PlxmfRsDir=/path/to/LXMF-rs."
}
includeBuild(lxmfSdk)
