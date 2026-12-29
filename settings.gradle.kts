pluginManagement {
    repositories {
        val useMirrors = System.getenv("GITHUB_ACTIONS") != "true"
        if (useMirrors) maven("https://maven.aliyun.com/repository/google") {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        if (useMirrors) maven("https://maven.aliyun.com/repository/public")
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        val central = mavenCentral()
        if (!useMirrors) exclusiveContent {
            forRepositories(central)
            filter { includeGroupByRegex("com\\.google\\.devtools\\.ksp(\\..*)?") }
        }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        val useMirrors = System.getenv("GITHUB_ACTIONS") != "true"
        if (useMirrors) maven("https://maven.aliyun.com/repository/google") {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        if (useMirrors) maven("https://maven.aliyun.com/repository/public")
        google()
        mavenCentral()
    }
}

rootProject.name = "Qwen3TtsAndroid"
include(":app")

