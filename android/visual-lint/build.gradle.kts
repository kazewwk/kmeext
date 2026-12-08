plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.kazewwk.kmeext.visuallint"
    compileSdk = 37
    defaultConfig { minSdk = 27 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    testOptions.unitTests.isIncludeAndroidResources = true
}

dependencies {
    implementation(project(":android:render"))
    implementation(project(":core:theme"))
    implementation(libs.kotlinx.serialization.json)
    compileOnly(libs.robolectric)
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
}
