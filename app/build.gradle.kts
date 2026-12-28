import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.ivan.ai"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ivan.ai.next"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField(
            "String",
            "GIGACHAT_AUTH_KEY",
            "\"${(System.getenv("GIGACHAT_AUTH_KEY") ?: "").replace("\\", "\\\\").replace("\"", "\\\"")}\""
        )
    }

    signingConfigs {
        getByName("debug") {
            val keystorePath = System.getenv("ANDROID_DEBUG_KEYSTORE_PATH")
            val keystorePassword = System.getenv("ANDROID_DEBUG_KEYSTORE_PASSWORD")
            val keyAliasValue = System.getenv("ANDROID_DEBUG_KEY_ALIAS")

            val persistentSigningValues = listOf(
                keystorePath,
                keystorePassword,
                keyAliasValue
            )

            if (persistentSigningValues.all { !it.isNullOrBlank() }) {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword!!
                keyAlias = keyAliasValue!!
                // The generated keystore uses the same password for the store and private key.
                keyPassword = keystorePassword!!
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
        buildConfig = true
    }

    testOptions {
        unitTests.all {
            it.testLogging {
                showStandardStreams = true
            }
        }
    }

    androidResources {
        noCompress += "zip"
    }

    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/voskAssets"))
    sourceSets.getByName("main").res.srcDir(layout.buildDirectory.dir("generated/gigachatCert/res"))

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.google.material)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}

val VOSK_MODEL_URL =
    "https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip"
val VOSK_MODEL_SHA256 =
    "961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4"
val VOSK_MODEL_SIZE = 46_236_750L

fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

val voskModelArchive = layout.buildDirectory.file(
    "generated/voskAssets/vosk-model-small-ru-0.22.zip"
)

val downloadVoskRussianModel by tasks.registering {
    outputs.file(voskModelArchive)
    outputs.upToDateWhen {
        val archive = voskModelArchive.get().asFile
        archive.isFile &&
            archive.length() == VOSK_MODEL_SIZE &&
            runCatching { sha256(archive) == VOSK_MODEL_SHA256 }.getOrDefault(false)
    }
    doLast {
        val archive = voskModelArchive.get().asFile
        if (archive.isFile &&
            archive.length() == VOSK_MODEL_SIZE &&
            sha256(archive) == VOSK_MODEL_SHA256
        ) {
            logger.lifecycle("Verified cached Vosk Russian model archive.")
        } else {
            archive.delete()
            archive.parentFile.mkdirs()
            logger.lifecycle("Downloading Vosk small Russian offline model (46.2 MB)…")
            val connection = URL(VOSK_MODEL_URL).openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 180_000
                setRequestProperty("User-Agent", "IvanAI-Android-Build")
            }
            connection.getInputStream().use { input ->
                archive.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            val actualSize = archive.length()
            val actualHash = sha256(archive)
            if (actualSize != VOSK_MODEL_SIZE || actualHash != VOSK_MODEL_SHA256) {
                archive.delete()
                throw GradleException(
                    "Vosk model integrity check failed: bytes=$actualSize sha256=$actualHash"
                )
            }
            logger.lifecycle("Vosk Russian model archive SHA-256 verified.")
        }
    }
}

val gigachatRootCaFile = layout.buildDirectory.file(
    "generated/gigachatCert/res/raw/russian_trusted_root_ca.crt"
)
val GIGACHAT_ROOT_CA_URL =
    "https://gu-st.ru/content/lending/russian_trusted_root_ca_pem.crt"
val GIGACHAT_ROOT_CA_SHA256 =
    "D26D2D0231B7C39F92CC738512BA54103519E4405D68B5BD703E9788CA8ECF31"

fun isVerifiedGigaChatRootCa(file: File): Boolean = runCatching {
    if (!file.isFile || file.length() !in 1_000L..20_000L) return@runCatching false
    val certificate = file.inputStream().use {
        CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
    }
    val fingerprint = MessageDigest.getInstance("SHA-256")
        .digest(certificate.encoded)
        .joinToString("") { "%02X".format(it) }
    certificate.basicConstraints >= 0 &&
        certificate.subjectX500Principal.name.contains("Russian Trusted Root CA") &&
        fingerprint == GIGACHAT_ROOT_CA_SHA256
}.getOrDefault(false)

val downloadGigaChatRootCa by tasks.registering {
    outputs.file(gigachatRootCaFile)
    outputs.upToDateWhen { isVerifiedGigaChatRootCa(gigachatRootCaFile.get().asFile) }
    doLast {
        val certificateFile = gigachatRootCaFile.get().asFile
        if (!isVerifiedGigaChatRootCa(certificateFile)) {
            certificateFile.delete()
            certificateFile.parentFile.mkdirs()
            val connection = URL(GIGACHAT_ROOT_CA_URL).openConnection().apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "IvanAI-Android-Build")
            }
            connection.getInputStream().use { input ->
                certificateFile.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            if (!isVerifiedGigaChatRootCa(certificateFile)) {
                certificateFile.delete()
                throw GradleException(
                    "GigaChat root CA download failed fingerprint/CA validation. TLS verification remains enabled."
                )
            }
            logger.lifecycle("Official GigaChat root CA downloaded and SHA-256 verified.")
        } else {
            logger.lifecycle("Verified cached GigaChat root CA.")
        }
    }
}

tasks.named("preBuild").configure {
    dependsOn(downloadVoskRussianModel, downloadGigaChatRootCa)
}
