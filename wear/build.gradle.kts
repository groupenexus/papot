plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.papot.app"
    compileSdk = 34

    defaultConfig {
        // IMPORTANT: Même applicationId que :mobile pour que la montre et le S25 communiquent !
        applicationId = "com.papot.app"
        minSdk = 30
        targetSdk = 34
        versionCode = 2
        versionName = "1.0-wear"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
}
