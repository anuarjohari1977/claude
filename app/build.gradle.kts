plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.anuar.plan"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.anuar.plan"
        minSdk = 26
        targetSdk = 35
        val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = run
        versionName = "1.$run"
    }

    // Kunci tandatangan tetap (sama seperti LEGALS/DOCFIX) supaya kemas kini boleh dipasang terus.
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
    buildFeatures { buildConfig = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
