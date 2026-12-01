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
        if (providers.gradleProperty("auvyx.newPipeExperiment").isPresent) {
            maven(url = "https://jitpack.io") {
                content { includeGroup("com.github.TeamNewPipe"); includeGroupByRegex("com[.]github[.].*") }
            }
        }
    }
}
rootProject.name = "AUVYX"
include(":app")
