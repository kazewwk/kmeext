plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "io.github.kazewwk.kmeext"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "io.github.kazewwk.kmeext"
        minSdk = 27
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        // Real hosts are ARM; release ships ARM only. Debug adds x86_64 so the manager APK
        // installs on x86_64 emulators for UI smoke tests.
        ndk.abiFilters += setOf("arm64-v8a", "armeabi-v7a")
    }

    flavorDimensions += "framework"
    productFlavors {
        create("modern") {
            dimension = "framework"
            isDefault = true
        }
        create("legacy") {
            dimension = "framework"
        }
    }

    buildTypes {
        debug {
            ndk.abiFilters += "x86_64"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs.useLegacyPackaging = false
        resources {
            // These exclusions cover Java resources. Legal texts ship as Android assets under assets/licenses/.
            // libxposed reads its own entries under META-INF/xposed; keep them.
            excludes += setOf("META-INF/*.version", "META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            if (providers.gradleProperty("skipScreenshotTests").isPresent) {
                it.exclude("**/*ScreenshotTest*.class")
                it.failOnNoDiscoveredTests.set(false)
            }
        }
    }
}

dependencies {
    implementation(project(":manager:data"))
    implementation(project(":manager:kmeer-export"))
    implementation(project(":android:render"))
    implementation(project(":android:engine"))
    implementation(project(":adapters:qq"))
    implementation(project(":adapters:wechat"))
    "modernCompileOnly"(libs.libxposed.api)
    "legacyCompileOnly"("de.robv.android.xposed:api:82")
    implementation(libs.dexkit)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.coil.compose)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.kotlinx.coroutines.test)
}
