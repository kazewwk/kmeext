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

dependencies {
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
}
