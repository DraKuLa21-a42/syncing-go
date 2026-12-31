plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildNumber = (System.getenv("BUILD_NUMBER") ?: "1").toInt()
// Перевірка в емуляторі підставляє локальний сервер замість GitHub.
// Номер репозиторію замість назви: він не змінюється після перейменування.
val updateUrl = findProperty("updateUrl") as String?
    ?: "https://api.github.com/repositories/1516912398/releases/latest"
// Як часто перевіряти умови для встановлення. Тест скорочує паузу, щоб не чекати хвилинами.
val updateTickMs = (findProperty("updateTickMs") as String? ?: "60000").toLong()
val keystorePath: String? = System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() }

android {
    namespace = "io.github.drakula21a42.syncthing"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.drakula21a42.syncthing"
        minSdk = 30
        targetSdk = 35
        versionCode = buildNumber
        versionName = "0.3.$buildNumber"
        buildConfigField("String", "UPDATE_URL", "\"$updateUrl\"")
        buildConfigField("long", "UPDATE_TICK_MS", "${updateTickMs}L")
        manifestPlaceholders["cleartext"] = updateUrl.startsWith("http://")
        // Телефонам потрібен лише arm64; x86_64 збирається для перевірки в емуляторі.
        ndk { abiFilters += (findProperty("abi") as String? ?: "arm64-v8a") }
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = "syncthing"
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Без постійного ключа збірка підписується тимчасовим debug-ключем.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    // Ядро — виконуваний файл. Android дозволяє запускати його лише з папки
    // нативних бібліотек, тому воно має бути розпаковане під час встановлення.
    packaging { jniLibs { useLegacyPackaging = true } }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
