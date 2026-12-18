plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.alihan.nova"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.alihan.nova"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.7"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // Sabit imza: her yeni sürüm eskisinin üstüne kurulabilsin
    signingConfigs {
        getByName("debug") {
            storeFile = file("nova-debug.keystore")
            storePassword = "android"
            keyAlias = "novadebug"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    androidResources {
        noCompress += listOf("mdl", "fst", "int", "conf", "mat", "carpa")
    }
}

dependencies {
    // Telefonun içinde çalışan (internetsiz) "Nova" uyanma sözcüğü tanıyıcı
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
}
