plugins {
    alias(libs.plugins.android.application)
    // AGP 9 já traz o Kotlin embutido; só o plugin do compilador Compose é necessário.
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.escalaia.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.escalaia.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    androidResources { noCompress += "tflite" }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.datastore)
    implementation(libs.exifinterface)
    implementation(libs.coroutines.android)
    implementation(libs.litert)
    implementation(libs.litert.gpu)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
}
