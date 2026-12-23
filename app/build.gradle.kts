import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Ключ от servers.bin попадает в приложение двумя половинами, а не целиком
val vaultKey = rootProject.file("vault/key.hex").readText().trim().chunked(2).map { it.toInt(16) }
val vaultMask = MessageDigest.getInstance("SHA-256")
    .digest(vaultKey.joinToString().toByteArray()).map { it.toInt() and 0xff }

fun hex(bytes: List<Int>) = "\"" + bytes.joinToString("") { "%02x".format(it) } + "\""

android {
    namespace = "com.danik.vpn"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.danik.vpn"
        minSdk = 24
        targetSdk = 36
        // Номер растёт с каждой сборкой в GitHub Actions, поэтому новая версия ставится поверх старой
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        versionName = "1.0.$versionCode"
        buildConfigField("String", "VAULT_A", hex(vaultMask))
        buildConfigField("String", "VAULT_B", hex(vaultKey.zip(vaultMask) { a, b -> a xor b }))
    }

    signingConfigs {
        create("danik") {
            storeFile = file(System.getenv("DANIK_KEYSTORE") ?: "danik.p12")
            storePassword = System.getenv("DANIK_KEYSTORE_PASSWORD") ?: "danikvpn"
            keyAlias = System.getenv("DANIK_KEY_ALIAS") ?: "danik"
            keyPassword = storePassword
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs["danik"]
        }
        release {
            signingConfig = signingConfigs["danik"]
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        generateLocaleConfig = true
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        // Сжатые библиотеки: APK заметно меньше, а его передают друг другу файлом
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/*.version", "DebugProbesKt.bin")
    }
}

dependencies {
    implementation(project(":tunnel"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    implementation(libs.coroutines.android)

    // java.time на Android 7: без этого движок падает при разборе адреса сервера
    coreLibraryDesugaring(libs.desugar)

    testImplementation(libs.junit)
    testImplementation(libs.json)
}
