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
        // Tesseract4Android (offline Kannada OCR) is published via JitPack.
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "SecondSense"
include(":app")
