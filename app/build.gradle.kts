plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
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
    buildFeatures { compose = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.navigation:navigation-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    // Baca tulisan di foto lampiran, model ikut di dalam APK (berjalan di HP)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.android.material:material:1.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
