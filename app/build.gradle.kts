plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.starvcompanion"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xraydeath.starvviewcontrol.multilingual.stereo"
        minSdk = 29
        targetSdk = 35
        versionCode = 19
        versionName = "1.7.1-experimental"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.create("release") {
                storeFile = rootProject.file("release.keystore")
                storePassword = "starvviewcontrol"
                keyAlias = "starv"
                keyPassword = "starvviewcontrol"
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    lint {
        // lintVital не работает на JDK 25 из Android Studio
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.ui.tooling)
}
