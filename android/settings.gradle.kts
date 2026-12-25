pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "Tunisoum"
include(":domain", ":app", ":server")
// Serveur Ktor des versions 1.1 : gardé et testé, mais l'application ne l'utilise plus.
project(":server").projectDir = file("../server")
