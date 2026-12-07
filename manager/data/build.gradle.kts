import org.gradle.process.ExecOperations
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.kazewwk.kmeext.manager.data"
    compileSdk = 37

    buildFeatures.buildConfig = true

    defaultConfig {
        minSdk = 27
        buildConfigField("String", "GITHUB_REPOSITORY", "\"kazewwk/kmeext\"")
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

dependencies {
    api(project(":core:theme"))
    implementation(project(":core:kmeer"))
    api(project(":android:render"))
    api(libs.kotlinx.coroutines.android)
    implementation(libs.libxposed.service)
    implementation(libs.dexkit)
    implementation("androidx.work:work-runtime:2.11.0")
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(project(":android:engine"))
}

val builtInThemeTools = configurations.create("builtInThemeTools") {
    isCanBeConsumed = false
    attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
}

dependencies {
    add(builtInThemeTools.name, project(":core:theme"))
    testImplementation(libs.kotlinx.coroutines.test)
}

@CacheableTask
abstract class PackBuiltInThemes @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Classpath abstract val toolClasspath: ConfigurableFileCollection
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val themeDirectory: DirectoryProperty
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun pack() {
        val themes = themeDirectory.get().asFile
        val output = outputDirectory.get().dir("kmeext-themes").asFile
        output.deleteRecursively()
        output.mkdirs()
        val compat = themes.listFiles().orEmpty().filter {
            it.isDirectory && it.name.startsWith("kmeer.compat.")
        }.map { it.name }.sorted()
        val ids = listOf("kmeext.base.glass", "kmeext.sub.sakura") + compat
        for (id in ids) {
            exec.javaexec {
                classpath = toolClasspath
                mainClass.set("io.github.kazewwk.kmeext.theme.ThemeCliKt")
                args("pack", themes.resolve(id), output.resolve("$id.kxtheme"))
            }.assertNormalExitValue()
        }
        val versionPattern = Regex("""(?m)^\s*"version"\s*:\s*"([^"]+)"""")
        val versionCodePattern = Regex("""(?m)^\s*"versionCode"\s*:\s*(\d+)""")
        output.resolve("index.txt").writeText(ids.joinToString("\n", postfix = "\n") { id ->
            val manifest = themes.resolve("$id/manifest.json").readText()
            val version = checkNotNull(versionPattern.find(manifest)) { "Missing version for $id" }.groupValues[1]
            val code = versionCodePattern.find(manifest)?.groupValues?.get(1).orEmpty()
            "$id\t$version\t$code"
        })
    }
}

val packBuiltInThemes = tasks.register<PackBuiltInThemes>("packBuiltInThemes") {
    toolClasspath.from(builtInThemeTools)
    themeDirectory.set(rootProject.layout.projectDirectory.dir("themes"))
    outputDirectory.set(layout.buildDirectory.dir("generated/kmeextThemeAssets"))
}

androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(packBuiltInThemes, PackBuiltInThemes::outputDirectory)
}

tasks.withType<Test>().configureEach {
    inputs.property("kmeextKmeerSamples", providers.environmentVariable("KMEEXT_KMEER_SAMPLES").orElse(""))
}
