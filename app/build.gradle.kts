plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.gnssnavigator"
    compileSdk = 35
    buildFeatures { aidl = true }
    defaultConfig {
        applicationId = "com.example.gnssnavigator"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "0.11"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.mapsforge:mapsforge-map-android:0.30.0")
    implementation("org.mapsforge:mapsforge-map:0.30.0")
    implementation("org.mapsforge:mapsforge-map-reader:0.30.0")
}
