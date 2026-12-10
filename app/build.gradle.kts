plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.ivan.ai"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ivan.ai"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        getByName("debug") {
            val keystorePath = System.getenv("ANDROID_DEBUG_KEYSTORE_PATH")
            val keystorePassword = System.getenv("ANDROID_DEBUG_KEYSTORE_PASSWORD")
            val keyAliasValue = System.getenv("ANDROID_DEBUG_KEY_ALIAS")
            val keyPasswordValue = System.getenv("ANDROID_DEBUG_KEY_PASSWORD")

            val persistentSigningValues = listOf(
                keystorePath,
                keystorePassword,
                keyAliasValue,
                keyPasswordValue
            )

            if (persistentSigningValues.all { !it.isNullOrBlank() }) {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword!!
                keyAlias = keyAliasValue!!
                keyPassword = keyPasswordValue!!
            }
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        viewBinding = true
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
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.google.material)
    implementation(libs.androidx.recyclerview)
}
