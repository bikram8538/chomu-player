plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val signingPath = System.getenv("CHOMU_KEYSTORE_PATH")
android {
    namespace = "com.chomu.player"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.chomu.player"
        minSdk = 26
        targetSdk = 36
        versionCode = System.getenv("CHOMU_VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("CHOMU_VERSION_NAME") ?: "0.1.0"
        buildConfigField("boolean", "GITHUB_UPDATES", "true")
    }
    signingConfigs {
        if (!signingPath.isNullOrBlank()) {
            create("chomuRelease") {
                storeFile = file(signingPath)
                storePassword = System.getenv("CHOMU_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("CHOMU_KEY_ALIAS")
                keyPassword = System.getenv("CHOMU_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (!signingPath.isNullOrBlank()) signingConfig = signingConfigs.getByName("chomuRelease")
        }
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.media3:media3-exoplayer:1.8.1")
    implementation("androidx.media3:media3-ui:1.8.1")
    implementation("androidx.media3:media3-transformer:1.8.1")
    implementation("androidx.core:core:1.16.0")
}
