plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.kazewwk.velum.adapter.wechat"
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

dependencies {
    api(project(":android:engine"))
    implementation(project(":manager:data"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.core.ktx)
    compileOnly(libs.libxposed.api)
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
}
