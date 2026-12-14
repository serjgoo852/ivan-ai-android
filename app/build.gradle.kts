import java.io.File
import java.net.URL
import java.security.MessageDigest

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
        missingDimensionStrategy("parallelization", "standard")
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
    }

    androidResources {
        noCompress += "zip"
    }

    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/voskAssets"))
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/ocrAssets"))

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
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.google.material)
    implementation(libs.androidx.recyclerview)
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0")
    // Bundled model: works offline and does not depend on Google Play Services.
    implementation("com.google.mlkit:image-labeling:17.0.9")
    // ML Kit's internal POM requests the obsolete OkHttp 3.0.0; use the compatible patched 4.x line.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Standard single-threaded native OCR variant to limit CPU contention on phones.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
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


private val TESSDATA_FAST_COMMIT = "87416418657359cb625c412a48b6e1d6d41c29bd"
private val TESSERACT_MODEL_SPECS = mapOf(
    "rus.traineddata" to (3_861_738L to "b146cb2263acbc6383f8e92ea0ce759537687bb8"),
    "eng.traineddata" to (4_113_088L to "bbef4675053b5b468cdb477053e28b1c698ba08e")
)

fun gitBlobSha1(file: File): String {
    val digest = MessageDigest.getInstance("SHA-1")
    digest.update("blob ${file.length()}\u0000".toByteArray(Charsets.UTF_8))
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

val tesseractAssetsDirectory = layout.buildDirectory.dir("generated/ocrAssets/tessdata")
val downloadTesseractModels by tasks.registering {
    outputs.dir(tesseractAssetsDirectory)
    outputs.upToDateWhen {
        TESSERACT_MODEL_SPECS.all { (name, spec) ->
            val file = tesseractAssetsDirectory.get().file(name).asFile
            file.isFile && file.length() == spec.first &&
                runCatching { gitBlobSha1(file) == spec.second }.getOrDefault(false)
        }
    }
    doLast {
        val directory = tesseractAssetsDirectory.get().asFile
        directory.mkdirs()
        TESSERACT_MODEL_SPECS.forEach { (name, spec) ->
            val target = File(directory, name)
            val valid = target.isFile && target.length() == spec.first &&
                gitBlobSha1(target) == spec.second
            if (!valid) {
                target.delete()
                val url = URL(
                    "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/" +
                        "${TESSDATA_FAST_COMMIT}/${name}"
                )
                val connection = url.openConnection().apply {
                    connectTimeout = 30_000
                    readTimeout = 180_000
                    setRequestProperty("User-Agent", "IvanAI-Android-Build")
                }
                connection.getInputStream().use { input ->
                    target.outputStream().buffered().use { output -> input.copyTo(output) }
                }
                val actualSize = target.length()
                val actualBlobSha = gitBlobSha1(target)
                if (actualSize != spec.first || actualBlobSha != spec.second) {
                    target.delete()
                    throw GradleException(
                        "Tesseract model integrity check failed for ${name}: " +
                            "bytes=${actualSize}, gitBlobSha1=${actualBlobSha}"
                    )
                }
            }
        }
        logger.lifecycle("Pinned Russian and English Tesseract OCR models verified.")
    }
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

tasks.named("preBuild").configure {
    dependsOn(downloadVoskRussianModel, downloadTesseractModels)
}
