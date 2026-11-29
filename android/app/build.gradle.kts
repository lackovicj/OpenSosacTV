plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.lackovicj.opensosactv"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.lackovicj.opensosactv"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.2.0"
    }

    // Vlastní klíč z prostředí (CI secrets), jinak debug klíč. APK se dá
    // nainstalovat v obou případech; aktualizace přes starou verzi ale
    // projde jen se stejným klíčem.
    val keystore = System.getenv("ANDROID_KEYSTORE")
    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = file(keystore)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (keystore != null) "release" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.12.1")
}

val webIndex = file("src/main/assets/www/index.html")
tasks.named("preBuild") {
    doFirst {
        check(webIndex.exists()) { "Chybí web. V kořeni repa spusť: npm run build:android" }
    }
}
