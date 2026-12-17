plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "my.anuarjohari.testlab"
    compileSdk = 35
    defaultConfig {
        applicationId = "my.anuarjohari.testlab"
        minSdk = 26
        targetSdk = 35
        val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = run
        versionName = "1.$run"
        // Alamat portal lalai (boleh ditukar dalam app: menu › Tetapan portal)
        buildConfigField("String", "DEFAULT_URL", "\"https://testlab.kamk4u.link\"")
    }
    // Kunci tandatangan tetap dibaca daripada GitHub Secrets (tidak disimpan dalam repo).
    val ks = System.getenv("APP_KEYSTORE")
    signingConfigs {
        if (ks != null) create("fixed") {
            storeFile = file(ks)
            storePassword = System.getenv("APP_KS_PASS")
            keyAlias = System.getenv("APP_KS_ALIAS") ?: "legals"
            keyPassword = System.getenv("APP_KS_PASS")
        }
    }
    buildTypes {
        debug {
            isMinifyEnabled = false
            if (ks != null) signingConfig = signingConfigs.getByName("fixed")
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
}
