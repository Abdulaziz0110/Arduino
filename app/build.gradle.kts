plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

fun env(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

val keystoreFile = rootProject.file("signing/release.jks")

android {
    namespace = "uz.ardumobil.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "uz.ardumobil.app"
        minSdk = 26
        targetSdk = 35
        versionCode = (env("BUILD_NUMBER")?.toIntOrNull() ?: 1)
        versionName = "1.0." + (env("BUILD_NUMBER") ?: "0")
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    signingConfigs {
        create("release") {
            if (keystoreFile.isFile) {
                storeFile = keystoreFile
                storePassword = env("SIGNING_STORE_PASSWORD") ?: "ardumobil"
                keyAlias = env("SIGNING_KEY_ALIAS") ?: "ardumobil"
                keyPassword = env("SIGNING_KEY_PASSWORD") ?: "ardumobil"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (keystoreFile.isFile) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // avr-gcc dasturlari lib*.so nomi bilan saqlanadi va o'rnatishda diskka chiqarilishi shart
            useLegacyPackaging = true
            keepDebugSymbols += "**/*.so"
        }
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }

    androidResources {
        // toolchain zip'larini qayta siqmaslik
        noCompress += listOf("zip")
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = true
        // jniLibs ichidagi fayllar aslida bajariladigan dasturlar
        disable += listOf("UnsafeDynamicallyLoadedCode")
    }
}

dependencies {
    implementation(project(":core:engine"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.usb.serial)
    testImplementation(libs.junit)
}
