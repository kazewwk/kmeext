plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.kazewwk.kmeext.manager.interop"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    // Lab-contract predates the manager API. The manager lane owns these types once merged.
    val managerApi = rootProject.file(
        "manager/data/src/main/java/io/github/kazewwk/kmeext/manager/api/KmeerProjects.kt"
    )
    if (!managerApi.isFile) sourceSets.named("main") { kotlin.srcDir("src/standalone/java") }

    defaultConfig {
        minSdk = 27
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(project(":core:kmeer"))
    implementation(project(":core:theme"))
    implementation(project(":manager:data"))
    implementation(libs.kotlinx.coroutines.android)
    implementation("io.realm:realm-android-library:10.19.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation(libs.junit4)
}
