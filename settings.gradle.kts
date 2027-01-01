pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    // Repository order matters for plugin resolution in rate-limited environments:
    // Gradle treats a non-404 error (e.g. HTTP 429) as a hard failure that aborts the
    // whole resolution, so every artifact must find a clean 200/404 answer before any
    // rate-limited repository is consulted. Google's Storage mirror of Maven Central
    // serves everything published there (KSP, Kotlin plugins' implementations) without
    // rate limits; only Plugin-Portal-only artifacts (foojay, secrets, some markers)
    // need the Portal, which sits right after the mirror and before the rate-limited
    // repo.maven.apache.org.
    maven {
      name = "MavenCentralMirror"
      url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
    }
    gradlePluginPortal()
    mavenCentral()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    maven {
      name = "MavenCentralMirror"
      url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
    }
    mavenCentral()
  }
}

rootProject.name = "Mingo"

include(":app")
