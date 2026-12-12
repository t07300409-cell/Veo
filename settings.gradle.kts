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
        // Готовое ядро sing-box (libbox) в виде AAR.
        // Если JitPack недоступен — положите libbox.aar в app/libs/
        // (см. .github/workflows/build-libbox.yml и README).
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "Velo"
include(":app")
