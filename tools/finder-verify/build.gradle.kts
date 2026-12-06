plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

// Keep WeChat's desktop classpath independent from Android and the other host adapters.
val wechat = sourceSets.create("wechat")
val wechatDexKitAar = configurations.create("wechatDexKitAar") {
    isTransitive = false
}
dependencies {
    add(wechatDexKitAar.name, "org.luckypray:dexkit:${libs.versions.dexkit.get()}@aar")
    add(wechat.implementationConfigurationName, "com.google.flatbuffers:flatbuffers-java:23.5.26")
    add(wechat.implementationConfigurationName, libs.kotlinx.serialization.json)
    add(wechat.implementationConfigurationName, kotlin("stdlib"))
}
kotlin.sourceSets.named(wechat.name) {
    kotlin.srcDir("wechat")
    kotlin.srcDir(rootProject.file("adapters/wechat/src/main/java"))
    kotlin.srcDir(rootProject.file("android/engine/src/main/java"))
    kotlin.include("**/WechatVerify.kt", "**/WechatFinders.kt", "**/FinderSpec.kt")
}
val extractWechatDexKit = tasks.register<Sync>("extractWechatDexKit") {
    from({ zipTree(wechatDexKitAar.singleFile) })
    include("classes.jar")
    into(layout.buildDirectory.dir("wechat/dexkit"))
}
dependencies.add(wechat.implementationConfigurationName,
    files(extractWechatDexKit.map { it.destinationDir.resolve("classes.jar") }).builtBy(extractWechatDexKit))

tasks.register<JavaExec>("verifyWechat") {
    group = "verification"
    description = "Run all WeChat finders against an APK using desktop DexKit"
    classpath = wechat.runtimeClasspath
    mainClass.set("io.github.kazewwk.velum.tools.WechatVerifyKt")
    providers.gradleProperty("wechatDexKit").orNull?.let {
        systemProperty("java.library.path", rootProject.file(it).absolutePath)
    }
    providers.gradleProperty("wechatApk").orNull?.let { args(rootProject.file(it).absolutePath) }
    providers.gradleProperty("wechatSnapshot").orNull?.let { snapshot ->
        args(if (providers.gradleProperty("wechatWriteSnapshot").isPresent) "--write" else "--check",
            rootProject.file(snapshot).absolutePath)
    }
}
