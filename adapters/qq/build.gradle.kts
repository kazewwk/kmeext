plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.kazewwk.velum.adapter.qq"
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
    compileOnly(libs.libxposed.api)
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
}
