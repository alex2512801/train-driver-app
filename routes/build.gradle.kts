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
        versionCode = 76
        versionName = "1.66"
        // Сборка для других людей, у которых нет таблицы машиниста: gradle :routes:assembleDebug -PforOthers
        val forOthers = project.hasProperty("forOthers")
        buildConfigField("boolean", "OWN_TABLE", "${!forOthers}")
        // Номера приборов машиниста: в сборке для других их нет и внутри файла.
        buildConfigField("String", "OWN_CASSETTES", if (forOthers) "\"\"" else "\"1148637,16109821,10386,11119\"")
        buildConfigField("String", "OWN_USAVP", if (forOthers) "\"\"" else "\"1808825,1667348\"")
        resValue("string", "app_name", if (forOthers) "Учёт поездок" else "Маршруты")
        // Отдельная программа: на одном телефоне могут стоять обе.
        if (forOthers) applicationId = "ru.traindriver.trips"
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

    buildFeatures { buildConfig = true }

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

    // Библиотеки в APK сжаты: его скачивают в чате с телефона, важнее размер файла.
    packaging { jniLibs.useLegacyPackaging = true }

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
    // Диктовка без интернета, см. VoiceModel и speech/Recognizer.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    // Сканер документов с обрезкой по краям; сам сканер скачивает Google Play.
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    // Показания счётчиков с фотографии; модель внутри APK, интернет не нужен, см. MeterCamera.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    testImplementation("junit:junit:4.13.2")
    // В юнит-тестах android.jar даёт только заглушки org.json — нужна настоящая реализация.
    testImplementation("org.json:json:20240303")
}
