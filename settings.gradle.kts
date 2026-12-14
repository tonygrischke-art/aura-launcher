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
        // Local mirror of LiteRT-LM / QNN artifacts (not published to google()/mavenCentral()).
        maven { url = uri("/data/data/com.termux/files/home/aura-local-maven") }
        google()
        mavenCentral()
    }
}

rootProject.name = "aura-app"
include(":app")