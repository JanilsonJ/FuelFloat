plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.fuelfloat.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.fuelfloat.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }

    buildFeatures {
        viewBinding = true
    }

    dependencies {
        implementation("com.google.android.material:material:1.12.0")
        implementation("io.coil-kt:coil:2.7.0")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
