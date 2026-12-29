plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "org.sysreplace.viewer"
    compileSdk = 35
    defaultConfig {
        applicationId = "org.sysreplace.viewer"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.1"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    // github: what release.sh publishes, updates itself from GitHub, signed with this PC's key.
    // fdroid: for F-Droid, which builds, signs and updates it; no self-updater, fewer permissions.
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            resValue("bool", "sr_updater", "true")
            signingConfig = signingConfigs.getByName("debug")
        }
        create("fdroid") {
            dimension = "store"
            resValue("bool", "sr_updater", "false")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        resValues = true
    }
}

dependencies {
    implementation(project(":common"))
}
