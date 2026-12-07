plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.kazewwk.velum.adapter.wechat"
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
            it.systemProperty("velum.root", rootProject.projectDir.absolutePath)
            it.inputs.property("wechatShotPhase", providers.environmentVariable("VELUM_WECHAT_SHOT_PHASE").orElse(""))
            it.inputs.property("kmeerSamples", providers.environmentVariable("VELUM_KMEER_SAMPLES").orElse(""))
            it.inputs.property("wechatMikuTheme", providers.environmentVariable("VELUM_WECHAT_MIKU_THEME").orElse(""))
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
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testRuntimeOnly(libs.imageio.webp)
}
