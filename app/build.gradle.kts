plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val releaseStoreFile = providers.environmentVariable("RELEASE_STORE_FILE").orNull
val releaseStorePassword = providers.environmentVariable("RELEASE_STORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("RELEASE_KEY_ALIAS").orNull

android {
    namespace = "io.github.extrbxy.soundbridge"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.extrbxy.soundbridge"
        minSdk = 31
        targetSdk = 37
        versionCode = 11
        versionName = "0.2.0"
    }

    if (releaseStoreFile != null) {
        require(!releaseStorePassword.isNullOrBlank() && !releaseKeyAlias.isNullOrBlank()) {
            "Release signing requires RELEASE_STORE_PASSWORD and RELEASE_KEY_ALIAS."
        }
        signingConfigs.create("release") {
            storeFile = file(releaseStoreFile)
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            storeType = "PKCS12"
            keyPassword = releaseStorePassword
        }
    }

    if (providers.gradleProperty("soundBridgePreview").orNull == "true") {
        buildTypes.named("debug") {
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
        }
    }

    buildTypes.named("release") {
        optimization {
            enable = true
        }
        signingConfig = signingConfigs.findByName("release")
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
