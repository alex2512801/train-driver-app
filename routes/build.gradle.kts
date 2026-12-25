plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ru.traindriver.routes"
    compileSdk = 34

    defaultConfig {
        applicationId = "ru.traindriver.routes"
        minSdk = 26
        targetSdk = 34
        versionCode = 29
        versionName = "1.19"
        // Библиотека распознавания речи — только под настоящие телефоны, без эмуляторов.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // Тот же приём, что в app/build.gradle.kts (см. комментарий там) — один закоммиченный
    // keystore (routes/debug.keystore), чтобы подпись отладочной сборки не менялась между
    // разными машинами/запусками GitHub Actions.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    // Диктовка без интернета, см. VoiceModel.
    implementation("com.alphacephei:vosk-android:0.3.75")
    testImplementation("junit:junit:4.13.2")
    // В юнит-тестах android.jar даёт только заглушки org.json — нужна настоящая реализация.
    testImplementation("org.json:json:20240303")
}
