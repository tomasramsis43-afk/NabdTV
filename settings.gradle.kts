pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "jolo"
include(":app")
// The profile generator (emulator test) is only part of the build when a profile is being generated, so normal builds never depend on it.
if (providers.gradleProperty("genProfile").isPresent) include(":baselineprofile")
