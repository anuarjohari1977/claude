plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Build number increases automatically on every CI build. NOVA_BUILD is set by the workflow
// (run number + 100, so it is always higher than the first test builds).
val ciRun = (System.getenv("NOVA_BUILD") ?: ((System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt() + 100).toString()).toInt()
// GitHub "owner/repo" the APK is built from — the app checks this repo's Releases for updates.
val updateRepo = System.getenv("GITHUB_REPOSITORY") ?: ""
// Private settings: GitHub secrets, or the never-committed keystore/keystore.properties file.
val privateProps = java.util.Properties().also { p ->
    val f = file("${rootDir}/keystore/keystore.properties")
    if (f.exists()) f.inputStream().use { p.load(it) }
}
fun privateValue(env: String, key: String): String = System.getenv(env)?.takeIf { it.isNotBlank() } ?: privateProps.getProperty(key) ?: ""

android {
    namespace = "com.peribadi.novadoc"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.peribadi.novadoc"
        minSdk = 24
        targetSdk = 35
        versionCode = ciRun
        versionName = "1.0.$ciRun"
        resValue("string", "update_repo", updateRepo)
        // Default cloud share link, kept out of the source code (secret NOVA_CLOUD_URL)
        resValue("string", "default_cloud_url", privateValue("NOVA_CLOUD_URL", "cloudUrl"))
    }

    signingConfigs {
        create("release") {
            // Signing key: GitHub secrets (NOVA_KEYSTORE_*) when present, otherwise the private
            // keystore/ folder (keystore.properties + novadoc-release.jks), which is never committed.
            // Every build uses the SAME key, so new versions install as updates.
            storeFile = file(System.getenv("NOVA_KEYSTORE_FILE") ?: "${rootDir}/keystore/novadoc-release.jks")
            storePassword = privateValue("NOVA_KEYSTORE_PASSWORD", "storePassword")
            keyAlias = privateValue("NOVA_KEY_ALIAS", "keyAlias")
            keyPassword = privateValue("NOVA_KEY_PASSWORD", "keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    androidResources {
        // keep .mjs / .woff2 etc. uncompressed-friendly and never strip web assets
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:!CVS:!thumbs.db:!picasa.ini:!*~"
    }
}

dependencies {
    implementation("androidx.core:core:1.13.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
}
