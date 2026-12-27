import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing: put keystore details into keystore.properties (not committed).
val keyProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "io.kt3.game"
    compileSdk = 35
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "io.kt3.svyaz"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    signingConfigs {
        if (keyProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keyProps.getProperty("storeFile"))
                storePassword = keyProps.getProperty("storePassword")
                keyAlias = keyProps.getProperty("keyAlias")
                keyPassword = keyProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (keyProps.isNotEmpty()) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
        // A separate install keeps existing saves intact when the original signing key is offline.
        create("recovery") {
            initWith(getByName("release"))
            applicationIdSuffix = ".recovery"
            versionNameSuffix = "-recovery"
            signingConfig = signingConfigs.getByName("debug")
        }
        // The Actions runner uses a fresh debug certificate. Keep installed Recovery and Preview saves.
        create("preview") {
            initWith(getByName("recovery"))
            applicationIdSuffix = ".preview.graphics"
            versionNameSuffix = "-graphics"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging {
        // keep native libs compressed: the embedded Tailscale library is large
        jniLibs { useLegacyPackaging = true }
    }

    // a tiny C helper for OpenGL ES extension calls (on-chip MSAA in 3D)
    externalNativeBuild { ndkBuild { path = file("src/main/jni/Android.mk") } }
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":core"))
    implementation(files("libs/tailnet.aar"))
}
