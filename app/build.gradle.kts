plugins {
    id("com.android.application")
}

android {
    namespace = "com.sleepguard.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sleepguard.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.0.2"
    }

    buildTypes {
        getByName("debug") {
            isDebuggable = true
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity:1.9.2")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.fragment:fragment:1.8.3")
    implementation("androidx.lifecycle:lifecycle-livedata:2.8.6")
    implementation("androidx.documentfile:documentfile:1.0.1")
    // Supply real com.google.common.util.concurrent.ListenableFuture because the offline cache
    // pins listenablefuture to 9999.0-empty-to-avoid-conflict-with-guava.
    implementation("com.google.guava:guava:27.0.1-android")
    constraints {
        implementation("com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava")
        implementation("org.checkerframework:checker-compat-qual:2.5.3")
        implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
        implementation("androidx.arch.core:core-common:2.2.0")
        implementation("androidx.arch.core:core-runtime:2.2.0")
    }
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
