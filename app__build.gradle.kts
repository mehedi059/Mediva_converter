plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

fun v(name: String) = providers.gradleProperty(name).get()

android {
    namespace = "com.mehedi.mediva"
        compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.mehedi.mediva"
        minSdk = 29
        targetSdk = 36
        versionCode = 3
        versionName = "1.2.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:${v("composeBomVersion")}"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:${v("activityVersion")}")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:${v("coroutinesVersion")}")
    implementation("androidx.media3:media3-transformer:${v("media3Version")}")
    implementation("androidx.media3:media3-effect:${v("media3Version")}")
    implementation("androidx.media3:media3-common:${v("media3Version")}")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    implementation("androidx.media3:media3-exoplayer:${v("media3Version")}")

}
