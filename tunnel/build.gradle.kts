plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "org.amnezia.awg"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    ndkVersion = "27.3.13750724"

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        externalNativeBuild {
            cmake {
                targets("libwg-go.so")
                arguments("-DGRADLE_USER_HOME=${gradle.gradleUserHomeDir}")
            }
        }
    }
    externalNativeBuild {
        cmake {
            path("CMakeLists.txt")
            version = "3.31.5"
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.annotation)
    compileOnly(libs.jsr305)
    coreLibraryDesugaring(libs.desugar)
}
