pluginManagement {
  val fossOnly = providers.gradleProperty("fossOnly").isPresent ||
    (startParameter.taskNames.isNotEmpty() && startParameter.taskNames.all { it.contains("foss", ignoreCase = true) })
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
    if (!fossOnly) {
      maven(url = "https://maven.mappls.com/repository/mappls/") {
        content {
          includeGroupByRegex("com\\.mappls.*")
        }
      }
    }
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  val fossOnly = providers.gradleProperty("fossOnly").isPresent ||
    (startParameter.taskNames.isNotEmpty() && startParameter.taskNames.all { it.contains("foss", ignoreCase = true) })
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
    if (!fossOnly) {
      maven(url = "https://maven.mappls.com/repository/mappls/") {
        content {
          includeGroupByRegex("com\\.mappls.*")
        }
      }
    }
  }
}

rootProject.name = "OPACLY"

include(":app")
