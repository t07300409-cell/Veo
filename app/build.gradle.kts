plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.velo"
    // Compose 1.13 (BOM 2026.11) требует compileSdk 37.1 (minor-уровень API)
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "app.velo"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"

        // Ядро libbox собрано gomobile для этих ABI.
        ndk {
            abiFilters += setOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    // Подпись release-сборки.
    // В GitHub Actions задаются секреты VELO_KEYSTORE_BASE64, VELO_KEYSTORE_PASSWORD,
    // VELO_KEY_ALIAS, VELO_KEY_PASSWORD. Если секретов нет — workflow сам генерирует
    // keystore и передаёт эти переменные окружения (самоподписанный ключ).
    val ksPath: String? = System.getenv("VELO_KEYSTORE")
    signingConfigs {
        if (ksPath != null && file(ksPath).exists()) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = System.getenv("VELO_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("VELO_KEY_ALIAS")
                keyPassword = System.getenv("VELO_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (ksPath != null && file(ksPath).exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    // Встроенный Kotlin AGP 9 привязывает jvmTarget к compileOptions
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf("META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/DEPENDENCIES")
        }
        jniLibs {
            useLegacyPackaging = false
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    // Ядро sing-box для Android (gomobile-биндинги io.nekohasekai.libbox).
    // Локальный AAR имеет приоритет: положите app/libs/libbox.aar, если нужно
    // собрать ядро самостоятельно.
    if (file("libs/libbox.aar").exists()) {
        implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))
    } else {
        implementation("com.github.singbox-android:libbox:1.14.7")
    }

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.10.1")

    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.work:work-runtime-ktx:2.10.5")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
