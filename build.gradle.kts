plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.roborazzi) apply false
}

subprojects {
    if (path == ":adapters:qq" || path == ":adapters:wechat") {
        tasks.withType<Test>().configureEach {
            val lintMode = providers.gradleProperty("kmeext.visualLint").orElse("report").get()
            require(lintMode in setOf("report", "enforce"))
            systemProperty("kmeext.visualLint", lintMode)
            if (providers.gradleProperty("skipScreenshotTests").isPresent) {
                exclude("**/QqRenderBenchTest*.class", "**/*ScreenshotTest*.class")
            }
        }
    }
}
