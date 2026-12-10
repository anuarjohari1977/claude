plugins {
    id("com.android.library")
}

// Bundled copy of Termux's terminal-view library (Apache License 2.0, see NOTICE.txt)
android {
    namespace = "com.termux.view"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.annotation:annotation:1.9.1")
    api(project(":terminal-emulator"))
}
