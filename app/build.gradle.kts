plugins { id("com.android.application") }
android {
    namespace = "go.ogallery"
    compileSdk = 36
    defaultConfig {
        applicationId = "go.vidplayer"
        minSdk = 26
        targetSdk = 36
        versionCode = 152
        versionName = "1.7.3"
        ndk { abiFilters += "arm64-v8a" }
    }
    // Signing release dari environment (GitHub Secrets di CI). Tanpa env ini
    // build tetap jalan tapi APK-nya unsigned. Keystore tidak pernah di-commit.
    signingConfigs {
        val keystorePath = System.getenv("KEYSTORE_PATH")
        if (!keystorePath.isNullOrBlank()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }
    buildTypes { release {
        isMinifyEnabled = true; isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        signingConfigs.findByName("release")?.let { signingConfig = it }
    } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { viewBinding = true }
    packaging { jniLibs { useLegacyPackaging = true } }
    androidResources { localeFilters += "en" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.google.android.material:material:1.14.0")
implementation("dev.jdtech.mpv:libmpv:1.0.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
}
