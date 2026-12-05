plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.kazewwk.velum.manager.data"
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
    api(project(":core:theme"))
    api(project(":android:render"))
    api(libs.kotlinx.coroutines.android)
    implementation(libs.libxposed.service)
    implementation(libs.dexkit)
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
}
