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
            for (name in listOf("KMEEXT_W5_STAGE", "KMEEXT_W5_THEMES", "KMEEXT_W5_PAGES", "KMEEXT_W5_MARISA")) {
                it.inputs.property(name, providers.environmentVariable(name).orElse(""))
            }
            it.inputs.property("wechatShotPhase", providers.environmentVariable("KMEEXT_WECHAT_SHOT_PHASE").orElse(""))
            it.inputs.property("kmeerSamples", providers.environmentVariable("KMEEXT_KMEER_SAMPLES").orElse(""))
            it.inputs.property("velumKmeerSamples", providers.environmentVariable("VELUM_KMEER_SAMPLES").orElse(""))
            it.inputs.property("visualLintThemes", providers.environmentVariable("KMEEXT_VISUAL_LINT_THEMES").orElse(""))
            it.inputs.property("visualLintPages", providers.environmentVariable("KMEEXT_VISUAL_LINT_PAGES").orElse(""))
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

// Run the shared Kmeer sample preparation outside the Android sandbox.
val visualSamples = providers.environmentVariable("KMEEXT_KMEER_SAMPLES")
    .orElse(providers.environmentVariable("VELUM_KMEER_SAMPLES"))
if (visualSamples.isPresent && providers.environmentVariable("KMEEXT_WECHAT_SHOT_PHASE").isPresent) {
    val converted = rootProject.project(":adapters:qq").layout.buildDirectory.dir("qq-kmeer-samples")
    tasks.withType<Test>().configureEach {
        dependsOn(":adapters:qq:prepareQqKmeerHanaSample", ":adapters:qq:prepareQqKmeerScarletSample")
        inputs.dir(converted)
        systemProperty("kmeext.wechat.samplesConverted", converted.get().asFile.absolutePath)
    }
}

tasks.withType<Test>().configureEach {
    providers.environmentVariable("KMEEXT_WECHAT_VOICE_ASSETS").orNull?.let { inputs.dir(it) }
    for ((name, default) in mapOf("kmeext.visualLint" to "enforce", "kmeext.visualLintOutput" to "",
        "kmeext.visualLintShots" to "", "kmeext.visualLintRedlines" to "true")) {
        val value = providers.gradleProperty(name).orElse(default).get()
        if (value.isNotEmpty()) systemProperty(name, value)
    }
}
