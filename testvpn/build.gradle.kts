// Порожній VPN для перевірки в емуляторі (scripts/e2e.py). У реліз не входить.
plugins {
    id("com.android.application")
}

android {
    namespace = "io.github.drakula21a42.testvpn"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.drakula21a42.testvpn"
        minSdk = 30
        targetSdk = 34
        versionCode = 1
        versionName = "1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
