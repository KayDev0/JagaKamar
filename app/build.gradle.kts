plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "id.kaydev.jagakamar"
    compileSdk = 36
    defaultConfig {
        applicationId = "id.kaydev.jagakamar"
        minSdk = 26; targetSdk = 36
        versionCode = 6; versionName = "0.6"
    }
    System.getenv("KEYSTORE_FILE")?.let { berkas ->
        val tetap = signingConfigs.create("tetap") {
            storeFile = file(berkas)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = "jagakamar"
            keyPassword = System.getenv("KEYSTORE_PASSWORD")
        }
        buildTypes.getByName("release").signingConfig = tetap
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("com.google.zxing:core:3.5.3")
}
