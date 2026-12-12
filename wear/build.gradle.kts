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
        versionCode = 16
        versionName = "1.7.4"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.wear.tiles:tiles:1.4.1")
    implementation("androidx.wear.protolayout:protolayout:1.2.1")
    implementation("com.google.guava:guava:33.2.1-android")
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
}
