plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.anuar.docfix"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.anuar.docfix"
        minSdk = 26
        targetSdk = 35
        val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = run
        versionName = "2.$run"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // Kunci tandatangan tetap daripada GitHub Secrets (sama seperti LEGALS) supaya kemas kini boleh dipasang terus.
    val ks = System.getenv("LEGALS_KEYSTORE")
    signingConfigs {
        if (ks != null) create("fixed") {
            storeFile = file(ks)
            storePassword = System.getenv("LEGALS_KS_PASS")
            keyAlias = "legals"
            keyPassword = System.getenv("LEGALS_KS_PASS")
        }
    }
    buildTypes {
        debug {
            isMinifyEnabled = false
            if (ks != null) signingConfig = signingConfigs.getByName("fixed")
        }
        release {
            isMinifyEnabled = false
            signingConfig = if (ks != null) signingConfigs.getByName("fixed") else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*",
                "/META-INF/{AL2.0,LGPL2.1}"
            )
        }
    }
}

dependencies {
    // --- UI (Jetpack Compose) ---
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // --- Claude API (HTTP) ---
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // --- Dokumen: PDF (baca teks) ---
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // DOCX / PPTX dibaca & ditulis terus melalui XML (tanpa Apache POI, lebih ringan)
    // PDF pratonton & eksport guna android.graphics.pdf (terbina dalam Android)

    // --- Gambar: buang objek (inpainting), tajamkan, imbas dokumen ---
    implementation("org.opencv:opencv:4.10.0")

    // --- OCR dalam telefon (offline) ---
    implementation("com.google.mlkit:text-recognition:16.0.1")
}
