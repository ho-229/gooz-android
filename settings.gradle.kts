pluginManagement {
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
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        val local = java.util.Properties()
        file("local.properties").takeIf { it.isFile }?.inputStream()?.use(local::load)
        local.getProperty("gooz.arcoreRepository")?.let { path ->
            exclusiveContent {
                forRepository { maven { url = uri(path) } }
                filter { includeModule("com.google.ar", "core") }
            }
        }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "gooz"
include(":app")
