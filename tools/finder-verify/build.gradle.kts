plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

abstract class DexKitArchives @javax.inject.Inject constructor(val operations: org.gradle.api.file.ArchiveOperations)

val archiveOperations = objects.newInstance<DexKitArchives>().operations
val dexKitAar = configurations.create("dexKitAar") {
    isTransitive = false
}
val extractDexKit = tasks.register<Sync>("extractDexKit") {
    val archives = archiveOperations
    from(dexKitAar.elements.map { aar -> archives.zipTree(aar.single().asFile) })
    include("classes.jar")
    into(layout.buildDirectory.dir("dexkit"))
}
val dexKitJar = files(extractDexKit.map { it.destinationDir.resolve("classes.jar") }).builtBy(extractDexKit)

val wechat = sourceSets.create("wechat")
kotlin.sourceSets.main {
    kotlin.srcDir(rootProject.file("adapters/qq/src/main/java"))
    kotlin.include("**/QqFinders.kt", "**/VerifyQq.kt")
}
kotlin.sourceSets.named(wechat.name) {
    kotlin.srcDir("wechat")
    kotlin.srcDir(rootProject.file("adapters/wechat/src/main/java"))
    kotlin.srcDir(rootProject.file("android/engine/src/main/java"))
    kotlin.include("**/WechatVerify.kt", "**/WechatFinders.kt", "**/FinderSpec.kt")
}

dependencies {
    add(dexKitAar.name, "${libs.dexkit.get()}@aar")
    implementation(dexKitJar)
    implementation("com.google.flatbuffers:flatbuffers-java:23.5.26")
    implementation(libs.kotlinx.serialization.json)
    add(wechat.implementationConfigurationName, dexKitJar)
    add(wechat.implementationConfigurationName, "com.google.flatbuffers:flatbuffers-java:23.5.26")
    add(wechat.implementationConfigurationName, libs.kotlinx.serialization.json)
    add(wechat.implementationConfigurationName, kotlin("stdlib"))
}

tasks.register<JavaExec>("verifyQq") {
    group = "verification"
    description = "Run all QQ finders against an APK using desktop DexKit"
    workingDir(rootProject.layout.projectDirectory.asFile)
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("io.github.kazewwk.kmeext.finder.VerifyQqKt")
}

tasks.register<JavaExec>("verifyWechat") {
    group = "verification"
    description = "Run all WeChat finders against an APK using desktop DexKit"
    classpath = wechat.runtimeClasspath
    mainClass.set("io.github.kazewwk.kmeext.tools.WechatVerifyKt")
    providers.gradleProperty("wechatDexKit").orNull?.let {
        systemProperty("java.library.path", rootProject.file(it).absolutePath)
    }
    providers.gradleProperty("wechatApk").orNull?.let { args(rootProject.file(it).absolutePath) }
    providers.gradleProperty("wechatSnapshot").orNull?.let { snapshot ->
        args(if (providers.gradleProperty("wechatWriteSnapshot").isPresent) "--write" else "--check",
            rootProject.file(snapshot).absolutePath)
    }
}
