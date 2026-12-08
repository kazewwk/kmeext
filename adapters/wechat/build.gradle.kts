plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.kazewwk.kmeext.adapter.wechat"
    compileSdk = 37

    defaultConfig {
        minSdk = 27
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("kmeext.root", rootProject.projectDir.absolutePath)
            it.systemProperty("kmeext.visualLint", providers.gradleProperty("kmeext.visualLint").orElse("report").get())
            for (name in listOf("KMEEXT_W5_STAGE", "KMEEXT_W5_THEMES", "KMEEXT_W5_PAGES", "KMEEXT_W5_MARISA")) {
                it.inputs.property(name, providers.environmentVariable(name).orElse(""))
            }
            it.inputs.property("wechatShotPhase", providers.environmentVariable("KMEEXT_WECHAT_SHOT_PHASE").orElse(""))
            it.inputs.property("kmeerSamples", providers.environmentVariable("KMEEXT_KMEER_SAMPLES").orElse(""))
            it.inputs.property("wechatMikuTheme", providers.environmentVariable("KMEEXT_WECHAT_MIKU_THEME").orElse(""))
            if (providers.gradleProperty("skipScreenshotTests").isPresent) {
                it.exclude("**/*ScreenshotTest*.class")
            }
        }
    }
}

dependencies {
    api(project(":android:engine"))
    implementation(project(":manager:data"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.core.ktx)
    compileOnly(libs.libxposed.api)
    testImplementation(project(":core:kmeer"))
    testImplementation(project(":android:visual-lint"))
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testRuntimeOnly(libs.imageio.webp)
}
