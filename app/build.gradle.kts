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
        versionCode = 16
        versionName = "2.4.1"
    }
    // Kunci tanda tangan TIDAK disimpan di repo. Di CI kunci ditulis dari GitHub
    // Secrets (KEYSTORE_BASE64) ke app/debug.keystore; untuk build lokal, simpan
    // file yang sama di app/debug.keystore (sudah masuk .gitignore).
    // Kunci harus tetap sama agar APK baru bisa dipasang menimpa APK lama.
    signingConfigs {
        getByName("debug") {
            val ks = file(System.getenv("NOTIF_KEYSTORE_PATH") ?: "debug.keystore")
            if (ks.exists()) {
                storeFile = ks
                storePassword = System.getenv("NOTIF_KEYSTORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("NOTIF_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("NOTIF_KEY_PASSWORD") ?: "android"
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
