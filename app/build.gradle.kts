plugins { id("com.android.application") }
android {
    namespace = "go.ogallery"
    compileSdk = 36
    defaultConfig {
        applicationId = "go.ogallery"
        minSdk = 26
        targetSdk = 36
        versionCode = 87
        versionName = "1.0.86"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildTypes { release { isMinifyEnabled = true; isShrinkResources = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt")) } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { viewBinding = true }
    androidResources { localeFilters += "en" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation(files("libs/nextlib-custom.aar"))
    implementation(files("libs/nextlib-mediainfo.aar"))
    implementation("androidx.recyclerview:recyclerview:1.4.0")
}
