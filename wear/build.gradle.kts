plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "de.janot97.lkwspesen"
    compileSdk = 35
    defaultConfig {
        applicationId = "de.janot97.lkwspesen"
        minSdk = 29
        targetSdk = 35
        versionCode = 11
        versionName = "1.6.4"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
}
