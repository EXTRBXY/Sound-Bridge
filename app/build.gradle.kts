plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val releaseStoreFile = providers.environmentVariable("RELEASE_STORE_FILE").orNull
val releaseStorePassword = providers.environmentVariable("RELEASE_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("RELEASE_KEY_ALIAS").orNull

android {
    namespace = "dev.soundbridge.poc"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.soundbridge.poc"
        minSdk = 31
        targetSdk = 37
        versionCode = 4
        versionName = "0.1.0"
    }

    if (releaseStoreFile != null) {
        require(!releaseStorePassword.isNullOrBlank() && !releaseKeyAlias.isNullOrBlank()) {
            "Release signing requires RELEASE_STORE_PASSWORD and RELEASE_KEY_ALIAS."
        }
        val releaseSigning = signingConfigs.create("release") {
            storeFile = file(releaseStoreFile)
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            storeType = "PKCS12"
            keyPassword = releaseStorePassword
        }
        buildTypes.named("release") {
            signingConfig = releaseSigning
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    lint {
        abortOnError = true
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.coroutines.android)
    implementation(libs.lifecycle.runtime.compose)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
