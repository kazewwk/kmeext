plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.kazewwk.kmeext.adapter.qq"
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
    }
}

val qqSampleConverter by configurations.creating

dependencies {
    api(project(":android:engine"))
    implementation(project(":manager:data"))
    implementation(libs.androidx.core.ktx)
    compileOnly(libs.libxposed.api)
    add(qqSampleConverter.name, project(":core:kmeer"))
    add(qqSampleConverter.name, libs.imageio.webp)
    testImplementation(project(":android:visual-lint"))
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
}


// The module can restore Kmeer's default shortcuts even when an older converted bundle
// replaced every inherited asset reference. Package the Flan menu's base artwork for the same reason.
abstract class PackQqInputFallbacks : Sync() {
    @get:OutputDirectory abstract val resourceDirectory: DirectoryProperty
}

val qqInputFallbacks = tasks.register<PackQqInputFallbacks>("packQqInputFallbacks") {
    resourceDirectory.set(layout.buildDirectory.dir("generated/qq-input-resources"))
    into(resourceDirectory)
    for (module in listOf("amai", "breeze", "hana", "ocha", "rrine", "scarlet", "usagi")) {
        from(rootProject.layout.projectDirectory.dir("themes/kmeer.compat.$module/assets/kmeer")) {
            include("chat_input_ico_menuyy.qhd.png", "chat_input_ico_menuxc.qhd.png", "chat_input_ico_menuxj.qhd.png",
                "chat_input_ico_menuhb.qhd.png", "chat_input_ico_menubq.qhd.png", "chat_input_ico_menugd.qhd.png")
            into("kmeext-qq-input/$module")
        }
    }
    from(rootProject.layout.projectDirectory.dir("themes/kmeer.compat.hana/assets/kmeer")) {
        include("chat_titlebar_ico_back.qhd.png", "chat_titlebar_ico_backun.qhd.png", "chat_titlebar_ico_menu.qhd.png")
        into("kmeext-qq-input/hana")
    }
    // Some source slots predate the theme schema or were unused in earlier installed bundles.
    for (module in listOf("hana", "scarlet", "usagi", "rrine", "amai", "ocha", "breeze")) {
        from(rootProject.layout.projectDirectory.dir("themes/kmeer.compat.$module/assets/kmeer")) {
            include("side_top_*.qhd.*", "side_bottom_*.qhd.*", "side_center_*.qhd.*",
                "side_card_*.qhd.*", "side_head_fg.qhd.*", "side_slide_control_ico.qhd.*", "side_main_bg_2.qhd.*",
                "side_bar_*.qhd.*", "side_name_bg.qhd.*", "side_top_re_ico.qhd.*", "side_menu_assist_bg.qhd.*", "side_more.svg")
            into("kmeext-qq-drawer/$module")
        }
    }
    from(rootProject.layout.projectDirectory.dir("themes/kmeer.compat.scarlet/assets/kmeer")) {
        include("home_popmenu_ico_open.qhd.png", "home_popmenu_ico_scan.qhd.png",
            "home_popmenu_ico_mod.qhd.png", "home_popmenu_ico_set.qhd.png",
            "home_popmenu_ico_channel.svg")
        into("kmeext-qq-home")
    }
}
androidComponents.onVariants { variant ->
    variant.sources.resources?.addGeneratedSourceDirectory(qqInputFallbacks, PackQqInputFallbacks::resourceDirectory)
}

val qqSamples = providers.environmentVariable("KMEEXT_KMEER_SAMPLES").orNull
    ?: providers.environmentVariable("VELUM_KMEER_SAMPLES").orNull
val qqSampleOutput = layout.buildDirectory.dir("qq-kmeer-samples")
val qqThemes = rootProject.layout.projectDirectory.dir("themes")
val prepareQqSamples = if (qqSamples == null) emptyList() else listOf(
    Triple("Hana", "初音未来1.0（花翼）.zip", "hana"),
    Triple("Scarlet", "魔理沙1.0（芙兰）.zip", "scarlet"),
).map { (label, zip, module) ->
    val input = file(qqSamples).resolve(zip)
    val output = qqSampleOutput.map { it.dir(module) }
    tasks.register<JavaExec>("prepareQqKmeer${label}Sample") {
        classpath = qqSampleConverter
        mainClass.set("io.github.kazewwk.kmeext.kmeer.KmeerCliKt")
        inputs.file(input)
        inputs.dir(qqThemes)
        outputs.dir(output)
        val destination = output.get().asFile
        args("convert", input.absolutePath, destination.absolutePath, "--base-dir", qqThemes.asFile.absolutePath)
        doFirst {
            if (destination.exists() && !destination.deleteRecursively()) {
                error("Could not replace QQ sample output at ${destination.absolutePath}")
            }
        }
    }
}

tasks.withType<Test>().configureEach {
    inputs.property("kmeextKmeerSamples", qqSamples.orEmpty())
    if (prepareQqSamples.isNotEmpty()) {
        dependsOn(prepareQqSamples)
        inputs.dir(qqSampleOutput)
        systemProperty("kmeext.qq.samplesConverted", qqSampleOutput.get().asFile.absolutePath)
    }
}

val qqShotPhase = providers.gradleProperty("qqShotPhase")
tasks.withType<Test>().configureEach {
    providers.gradleProperty("qqKmeerReferenceDir").orNull?.let {
        systemProperty("kmeext.qq.referenceDir", file(it).absolutePath)
    }
    if (qqShotPhase.isPresent) {
        val phase = qqShotPhase.get()
        require(phase == "before" || phase == "after")
        val directory = providers.gradleProperty("qqShotDirectory").orNull?.let(::file)
            ?: rootProject.layout.projectDirectory.dir(".collab/shots/qq").asFile
        val themes = providers.gradleProperty("qqShotThemes").orElse("").get()
        systemProperty("kmeext.qq.shotThemes", themes)
        systemProperty("kmeext.qq.shotPages", providers.gradleProperty("qqShotPages").orElse("").get())
        systemProperty("kmeext.qq.shotPhase", phase)
        systemProperty("kmeext.qq.shotSuffix", providers.gradleProperty("qqShotSuffix").orElse("").get())
        systemProperty("kmeext.qq.shotCases", providers.gradleProperty("qqShotCases").orElse("").get())
        systemProperty("kmeext.qq.shotDirectory", directory.absolutePath)
        maxHeapSize = "1g"
        outputs.cacheIf { false }
        outputs.upToDateWhen { false }
    }
}

tasks.withType<Test>().configureEach {
    providers.gradleProperty("qqHostVoiceIcon").orNull?.let { path ->
        inputs.file(file(path))
        systemProperty("kmeext.qq.hostVoiceIcon", file(path).absolutePath)
    }
    for ((name, default) in mapOf("kmeext.visualLint" to "enforce", "kmeext.visualLintOutput" to "",
        "kmeext.visualLintShots" to "", "kmeext.visualLintRedlines" to "true")) {
        val value = providers.gradleProperty(name).orElse(default).get()
        if (value.isNotEmpty()) systemProperty(name, value)
    }
}
