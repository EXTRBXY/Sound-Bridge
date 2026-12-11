plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "dev.soundbridge.poc"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.soundbridge.poc"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-poc"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
    }
}

dependencies {
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
