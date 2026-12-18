pluginManagement {
    repositories {
        maven {
            name = "LocalRepo"
            url = uri(settingsDir.resolve("local-repo"))
        }
        mavenCentral()
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven {
            name = "LocalRepo"
            url = uri(settingsDir.resolve("local-repo"))
        }
        mavenCentral()
        google()
        gradlePluginPortal()
    }
}

rootProject.name = "SMSForwarder"
include(":app")
