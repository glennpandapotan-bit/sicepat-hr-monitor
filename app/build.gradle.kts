plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.sicepat.hrmonitor"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sicepat.hrmonitor"
        minSdk = 29
        targetSdk = 35
        // Nomor versi otomatis dari GitHub Actions (nomor build)
        val buildNo = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = buildNo
        versionName = "1.0.$buildNo"
    }

    // Kunci tanda tangan tetap (dari GitHub Secret KEYSTORE_BASE64), supaya APK baru
    // bisa di-install menimpa versi lama tanpa uninstall. Kunci TIDAK disimpan di repo.
    val keystore = file("release.keystore")
    val pass = System.getenv("KEYSTORE_PASSWORD") ?: "hrmonitor"
    signingConfigs {
        if (keystore.exists()) {
            create("app") {
                storeFile = keystore
                storePassword = pass
                keyAlias = "hrmonitor"
                keyPassword = pass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // tanpa kunci: pakai kunci debug (update harus uninstall dulu)
            signingConfig = signingConfigs.findByName("app") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
}
