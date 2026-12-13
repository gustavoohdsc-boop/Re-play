pluginManagement {
    repositories {
        google { content { includeGroupByRegex("androidx(\\..*)?"); includeGroupByRegex("com\\.android(\\..*)?"); includeGroupByRegex("com\\.google\\.(testing|android)(\\..*)?") } }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { maven { url = uri("app/repo"); content { includeGroup("com.android.tools") } } }
    repositories {
        google {
            content {
                includeGroupByRegex("androidx(\\..*)?")
                includeGroupByRegex("com\\.android(\\..*)?")
                includeGroupByRegex("com\\.google\\.(testing|android)(\\..*)?")
            }
        }
        mavenCentral()
    }
}
rootProject.name = "Re-play"
include(":app")
