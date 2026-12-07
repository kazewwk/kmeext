plugins {
    application
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
}

application {
    mainClass.set("io.github.kazewwk.kmeext.theme.ThemeCliKt")
}

dependencies {
    api(libs.kotlinx.serialization.json)
    testImplementation(platform(libs.junit5.bom))
    testImplementation(libs.junit5.jupiter)
    testRuntimeOnly(libs.junit5.launcher)
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    systemProperty("kmeext.root", rootProject.projectDir.absolutePath)
}

tasks.named<JavaExec>("run") {
    workingDir(rootProject.projectDir)
}
