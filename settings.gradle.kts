pluginManagement {
    includeBuild("build-logic")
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
        // aun-core (Rust core + UniFFI Kotlin) AAR, straight from the public AlUmmahNowCore GitHub
        // release, so builds need no GitHub Packages token. Version: `aunCore` in libs.versions.toml.
        // brand-name: not shown (the repository)
        ivy("https://github.com/Al-Ummah-Now/AlUmmahNowCore/releases/download") {
            // brand-name: not shown
            name = "AlUmmahNowCoreReleases"
            patternLayout { artifact("v[revision]/[artifact]-[revision].[ext]") }
            metadataSources { artifact() }
            content { includeModule("net.alummahnow", "aun-core") }
        }
    }
}

// brand-name: not shown (this repository)
rootProject.name = "AlUmmahNowAndroid"

// Shared libraries
include(":core-bridge")
include(":design")
include(":picture")
include(":player")
include(":integrity-play")
include(":push")
include(":widget-parts")

// Features
include(":feature-home")
include(":feature-watch")
include(":feature-tv")
include(":feature-upload")
include(":feature-studio")
include(":feature-duplicates")
include(":feature-playlist-suggest")
include(":feature-editor")
include(":feature-live")
include(":feature-tags")
include(":feature-collaborations")
include(":feature-passkey")
include(":feature-account")
include(":feature-viewer")

// Apps
include(":viewer-mobile")
include(":viewer-instant")
include(":viewer-tv")
include(":studio-mobile")
// One Admin app serves every brand, so a build of another brand (-Paun.brand, docs/BRANDS.md) leaves it out.
if (providers.gradleProperty("aun.brand").orNull.orEmpty() in setOf("", "default")) include(":admin-mobile")
