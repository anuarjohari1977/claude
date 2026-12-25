plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Nombor build GitHub Actions = versionCode (untuk auto-update)
val runNo = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "com.anuar.isdsync"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.anuar.isdsync"
        minSdk = 29
        targetSdk = 34
        versionCode = runNo
        versionName = "1.$runNo"
    }

    signingConfigs {
        create("fixed") {
            storeFile = file("isd.keystore")
            storePassword = "anuarisd"
            keyAlias = "isd"
            keyPassword = "anuarisd"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("fixed") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixed")
        }
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
}
