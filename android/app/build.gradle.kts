plugins { id("com.android.application") }

android {
    namespace = "app.apbettermap.mobile"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.apbettermap.mobile"
        minSdk = 29
        targetSdk = 36
        versionCode = 8
        versionName = "0.3.4"
    }
    buildTypes {
        release {
            // Keep installs with the original development signing key upgradable independently.
            applicationIdSuffix = ".release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources { noCompress += listOf("atlas", "idx") }
    sourceSets["main"].jniLibs.srcDir("../generated/jniLibs")
}
