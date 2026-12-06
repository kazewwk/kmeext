plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

abstract class QqArchives @javax.inject.Inject constructor(val operations: org.gradle.api.file.ArchiveOperations)

val qqArchiveOperations = objects.newInstance<QqArchives>().operations
val qqDexKit = configurations.create("qqDexKit") {
    isTransitive = false
}
val unpackQqDexKit = tasks.register<Sync>("unpackQqDexKit") {
    val archives = qqArchiveOperations
    from(qqDexKit.elements.map { aar -> archives.zipTree(aar.single().asFile) })
    include("classes.jar")
    into(layout.buildDirectory.dir("qq-dexkit"))
}

kotlin.sourceSets.main {
    kotlin.srcDir(project(":adapters:qq").file("src/main/java"))
    kotlin.include("**/QqFinders.kt", "**/VerifyQq.kt")
}

dependencies {
    add(qqDexKit.name, "${libs.dexkit.get()}@aar")
    implementation(files(unpackQqDexKit.map { it.destinationDir.resolve("classes.jar") }).builtBy(unpackQqDexKit))
    implementation("com.google.flatbuffers:flatbuffers-java:23.5.26")
    implementation(libs.kotlinx.serialization.json)
}

tasks.register<JavaExec>("verifyQq") {
    group = "verification"
    workingDir(rootProject.layout.projectDirectory.asFile)
    description = "Run Velum QQ finders against unmodified QQ APKs on desktop"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("io.github.kazewwk.velum.finder.VerifyQqKt")
}
