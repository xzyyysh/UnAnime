plugins {
    alias(libs.plugins.android.library)
}

val sdkAar = file("libs/m2/com/discord/discord_partner_sdk/1.0/discord_partner_sdk-1.0.aar")
val hasSdk = sdkAar.exists()

android {
    namespace = "com.unanimetv.dc"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 28
        consumerProguardFiles("consumer-rules.pro")
        if (hasSdk) {
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
        }
    }

    buildFeatures {
        prefab = hasSdk
    }

    if (hasSdk) {
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = "3.22.1"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    if (hasSdk) implementation("com.discord:discord_partner_sdk:1.0")
    implementation(libs.kotlinx.coroutines.core)
}
