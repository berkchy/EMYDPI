plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.yigitislamoglu.emydpi"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.yigitislamoglu.emydpi"
        minSdk = 29
        targetSdk = 36
        versionCode = 18
        versionName = "3.2.11"

        ndk {
            // En hafif paket: yalnızca arm64-v8a (Android 10+ cihazların neredeyse tamamı 64-bit)
            abiFilters += listOf("arm64-v8a")
        }
        // Yalnızca Türkçe/İngilizce kaynaklar (kitaplıkların diğer dillerini pakete alma)
        resourceConfigurations += listOf("tr", "en")
    }

    signingConfigs {
        val ksPath = System.getenv("EMYDPI_KEYSTORE_PATH")
        if (!ksPath.isNullOrBlank()) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = System.getenv("EMYDPI_KEYSTORE_PASS") ?: ""
                keyAlias = System.getenv("EMYDPI_KEY_ALIAS") ?: ""
                keyPassword = System.getenv("EMYDPI_KEY_PASS") ?: ""
            }
        }
    }

    buildTypes {
        release {
            // En hafif release: R8 küçültme + kullanılmayan kaynakları at
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Asla debug imzası yok: release anahtarı yoksa imzasız kalır (CI bunu hata ile durdurur)
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

dependencies {
    implementation(files("libs/hev-socks5-tunnel.aar"))
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.google.android.material:material:1.13.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.1")
}
