plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "my.com.fhsb.legals"
    compileSdk = 35
    defaultConfig {
        applicationId = "my.com.fhsb.legals"
        minSdk = 26
        targetSdk = 35
        val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = run
        versionName = "1.$run"
    }
    // Kunci tandatangan tetap dibaca daripada GitHub Secrets (tidak disimpan dalam repo).
    val ks = System.getenv("LEGALS_KEYSTORE")
    signingConfigs {
        if (ks != null) create("legals") {
            storeFile = file(ks)
            storePassword = System.getenv("LEGALS_KS_PASS")
            keyAlias = "legals"
            keyPassword = System.getenv("LEGALS_KS_PASS")
        }
    }
    buildTypes {
        debug {
            isMinifyEnabled = false
            if (ks != null) signingConfig = signingConfigs.getByName("legals")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
