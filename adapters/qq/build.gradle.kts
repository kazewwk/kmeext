plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.kazewwk.velum.adapter.qq"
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
    compileOnly(libs.libxposed.api)
    add(qqSampleConverter.name, project(":core:kmeer"))
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
}


val qqSamples = providers.environmentVariable("VELUM_KMEER_SAMPLES").orNull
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
        mainClass.set("io.github.kazewwk.velum.kmeer.KmeerCliKt")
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
    inputs.property("velumKmeerSamples", qqSamples.orEmpty())
    if (prepareQqSamples.isNotEmpty()) {
        dependsOn(prepareQqSamples)
        inputs.dir(qqSampleOutput)
        systemProperty("velum.qq.samplesConverted", qqSampleOutput.get().asFile.absolutePath)
    }
}

val qqShotPhase = providers.gradleProperty("qqShotPhase")
tasks.withType<Test>().configureEach {
    if (qqShotPhase.isPresent) {
        val phase = qqShotPhase.get()
        require(phase == "before" || phase == "after")
        val directory = providers.gradleProperty("qqShotDirectory").orNull?.let(::file)
            ?: rootProject.layout.projectDirectory.dir(".collab/shots/qq").asFile
        providers.gradleProperty("qqKmeerReferenceDir").orNull?.let {
            systemProperty("velum.qq.referenceDir", file(it).absolutePath)
        }
        val themes = providers.gradleProperty("qqShotThemes").orElse("").get()
        systemProperty("velum.qq.shotThemes", themes)
        systemProperty("velum.qq.shotPages", providers.gradleProperty("qqShotPages").orElse("").get())
        systemProperty("velum.qq.shotPhase", phase)
        systemProperty("velum.qq.shotDirectory", directory.absolutePath)
        maxHeapSize = "1g"
        outputs.cacheIf { false }
        outputs.upToDateWhen { false }
    }
}
