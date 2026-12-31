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
        versionCode = 4
        versionName = "1.0.1"
        // Only our languages: drops the 80+ translations that the libraries bring along.
        resourceConfigurations += listOf("en", "pl")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            vcsInfo.include = false
        }
    }
    // github: what release.sh publishes in the System Replacements F-Droid repository, signed with this PC's key.
    // fdroid: for F-Droid, which builds, signs and updates it.
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            signingConfig = signingConfigs.getByName("debug")
        }
        create("fdroid") {
            dimension = "store"
        }
    }
    // The changelog for Settings > About: store/Viewer/… here, fastlane/… in the app's own repository.
    sourceSets["main"].assets.srcDirs(
        rootProject.file("store/Viewer/fastlane/metadata/android/en-US/changelogs"),
        rootProject.file("fastlane/metadata/android/en-US/changelogs"),
    )
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // No Google-encrypted dependency list in the APK (F-Droid and IzzyOnDroid ask for that).
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    // Files only Kotlin reflection and library version checks read.
    packaging { resources.excludes += listOf("kotlin/**", "META-INF/*.version", "META-INF/*.kotlin_module", "DebugProbesKt.bin") }
    buildFeatures {
        compose = true
        resValues = true
    }
}

dependencies {
    implementation(project(":common"))
}
