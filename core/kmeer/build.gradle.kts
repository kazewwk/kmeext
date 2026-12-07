plugins {
    application
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

application {
    mainClass.set("io.github.kazewwk.velum.kmeer.KmeerCliKt")
}

// Keep Java ImageIO providers on desktop classpaths only. Android uses BitmapFactory.
val desktopCodecs by configurations.creating {
    isCanBeConsumed = false
}

dependencies {
    add(desktopCodecs.name, libs.imageio.webp)
    testRuntimeOnly(libs.imageio.webp)
    implementation(project(":core:theme"))
    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.jupiter)
    testRuntimeOnly(libs.junit5.launcher)
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    inputs.property("velumKmeerSamples", providers.environmentVariable("VELUM_KMEER_SAMPLES").orElse(""))
    maxHeapSize = "1g"
    systemProperty("velum.root", rootProject.projectDir.absolutePath)
    testLogging.showStandardStreams = true
}

tasks.named<JavaExec>("run") {
    workingDir(rootProject.projectDir)
    classpath += desktopCodecs
}

tasks.named<CreateStartScripts>("startScripts") {
    classpath = files(classpath, desktopCodecs)
}

distributions.main {
    contents {
        from(desktopCodecs) { into("lib") }
    }
}
