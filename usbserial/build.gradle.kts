plugins {
    id("com.android.library")
}

// Bundled copy of usb-serial-for-android (MIT license, see LICENSE.txt and SOURCE.txt)
android {
    namespace = "com.hoho.android.usbserial"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = true
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.annotation:annotation:1.9.1")
}
