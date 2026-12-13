plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "id.notifspeaker"
    compileSdk = 34
    defaultConfig {
        applicationId = "id.notifspeaker"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "2.1"
    }
    // Kunci tetap (disimpan di repo) supaya setiap build bertanda tangan SAMA
    // dan APK baru bisa dipasang menimpa APK lama tanpa uninstall.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
