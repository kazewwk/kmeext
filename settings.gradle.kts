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
        exclusiveContent {
            forRepository { maven("https://api.xposed.info/") }
            filter { includeGroup("de.robv.android.xposed") }
        }
        google()
        mavenCentral()
    }
}

rootProject.name = "kmeext"

include(
    ":core:theme",
    ":core:kmeer",
    ":android:render",
    ":android:visual-lint",
    ":android:engine",
    ":adapters:qq",
    ":adapters:wechat",
    ":manager:data",
    ":manager:kmeer-export",
    ":app",
    ":tools:finder-verify",
)
