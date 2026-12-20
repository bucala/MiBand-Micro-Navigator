pluginManagement {
    repositories {
        if (!providers.gradleProperty("coreOnly").isPresent) google()
        mavenCentral()
        gradlePluginPortal()
    }
    // Verzie pluginov na jednom mieste; moduly ich aplikujú bez verzie.
    plugins {
        id("com.android.application") version "8.7.3"
        kotlin("android") version "2.1.0"
        kotlin("jvm") version "2.1.0"
        kotlin("plugin.serialization") version "2.1.0"
        kotlin("plugin.compose") version "2.1.0"
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        if (!providers.gradleProperty("coreOnly").isPresent) google()
        mavenCentral()
        // Xiaomi Wear Third-Party App SDK (.aar) – stiahnuť z Xiaomi developer portálu do app/libs/
        flatDir { dirs("app/libs") }
    }
}
rootProject.name = "MiBandMicroNavigator"
include(":core")
// :app vyžaduje Android SDK; v prostredí bez SDK spusti testy jadra: gradle -PcoreOnly :core:test
if (!providers.gradleProperty("coreOnly").isPresent) include(":app")
