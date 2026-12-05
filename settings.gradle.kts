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
    }
}

rootProject.name = "velum"

include(
    ":core:theme",
    ":core:kmeer",
    ":android:render",
    ":android:engine",
    ":adapters:qq",
    ":adapters:wechat",
    ":manager:data",
    ":app",
    ":tools:finder-verify",
)
