package com.ivan.ai

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Bundle
import android.graphics.Color
import android.widget.ScrollView
import android.widget.TextView
import android.util.Log
import android.provider.Settings
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.appcompat.app.AppCompatActivity
import android.widget.Toast
import java.io.BufferedOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import com.ivan.ai.databinding.ActivityMainBinding
import com.ivan.ai.service.OverlayForegroundService
import com.ivan.ai.service.OverlayImportContract
import com.ivan.ai.plugins.ui.PluginManagerDialog
import com.ivan.ai.plugins.radio.RadioStationStore
import com.ivan.ai.plugins.radio.RadioPlaybackState
import com.ivan.ai.plugins.radio.RadioMetadataDefaults
import com.ivan.ai.plugins.radio.MetadataSource
import com.ivan.ai.plugins.ui.RadioDialog


class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var radioFullscreenPending = false

    private val documentPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        forwardImportedUri(uri, isActivation = false)
    }
    private val activationPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        forwardImportedUri(uri, isActivation = true)
    }

    private var onRadioStationsImported: ((Result<Int>) -> Unit)? = null
    private var onPluginPackageImported: ((com.ivan.ai.plugins.catalog.PluginInstallPayload) -> Unit)? = null
    private val pluginPackagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = onPluginPackageImported
        onPluginPackageImported = null
        if (uri != null && callback != null) {
            val result = runCatching {
                val input = contentResolver.openInputStream(uri) ?: error(getString(R.string.ui_error_open_plugin_file))
                val bytes = java.io.ByteArrayOutputStream()
                input.use { stream ->
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 600 * 1024) { getString(R.string.ui_error_plugin_package_too_large) }
                        bytes.write(buffer, 0, count)
                    }
                }
                val data = bytes.toByteArray()
                require(data.isNotEmpty()) { getString(R.string.ui_error_empty_plugin_file) }
                if (data.size >= 2 && data[0] == 0x50.toByte() && data[1] == 0x4B.toByte()) {
                    com.ivan.ai.plugins.catalog.PluginPackageArchive.parsePayload(java.io.ByteArrayInputStream(data))
                } else {
                    com.ivan.ai.plugins.catalog.PluginInstallPayload.parseJson(String(data, Charsets.UTF_8))
                }
            }
            result.onSuccess(callback).onFailure { error ->
                Log.e("IvanAI.Plugins", "Plugin ZIP import failed", error)
                Toast.makeText(this, getString(R.string.plugins_import_error, error.message ?: error.javaClass.simpleName), Toast.LENGTH_LONG).show()
            }
        }
    }
    private val radioStationPackPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = onRadioStationsImported
        onRadioStationsImported = null
        if (callback != null) {
            val result = if (uri == null) Result.failure(java.util.concurrent.CancellationException(getString(R.string.ui_import_cancelled)))
                else runCatching { importRadioStationPack(uri) }
            callback(result)
        }
    }

    private val cameraScreen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val photoUri = result.data?.data
        if (result.resultCode == RESULT_OK && photoUri != null) {
            Log.i("IvanAI.Camera", "CAMERA_RESULT_RECEIVED: uri=$photoUri; forwarding to chat draft")
            forwardImportedUri(
                photoUri,
                isActivation = false,
                openChatAfterImport = true
            )
        } else if (result.resultCode == RESULT_OK) {
            Log.e("IvanAI.Camera", "CAMERA_RESULT_EMPTY: camera returned RESULT_OK without a photo URI")
            Toast.makeText(this, R.string.camera_capture_failed, Toast.LENGTH_LONG).show()
            restoreOverlayPanel()
        } else {
            Log.i("IvanAI.Camera", "CAMERA_RESULT_CANCELLED: resultCode=${result.resultCode}")
            restoreOverlayPanel()
        }
    }

    private var pendingPluginPng: ByteArray? = null

    private val pluginPngSaver =
        registerForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
            val png = pendingPluginPng
            pendingPluginPng = null
            if (uri == null || png == null) return@registerForActivityResult
            val saved = runCatching {
                val output = contentResolver.openOutputStream(uri)
                    ?: error(getString(R.string.ui_error_open_destination_file))
                output.use { it.write(png) }
            }
            Toast.makeText(
                this,
                if (saved.isSuccess) R.string.plugin_png_saved else R.string.plugin_png_save_failed,
                Toast.LENGTH_LONG
            ).show()
            saved.exceptionOrNull()?.let { Log.e("IvanAI.Plugins", "PNG export failed", it) }
        }

    private val requestAudioPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                binding.overlayStatus.text = getString(R.string.microphone_permission_denied)
            }
            startOverlayService()
        }

    private val radioPluginPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) handleRadioPluginFile(uri)
    }

    private var pendingRadioPluginApk: File? = null
    private val extractedRadioPluginSaver =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")) { outputUri ->
            val apk = pendingRadioPluginApk
            pendingRadioPluginApk = null
            if (outputUri == null || apk == null) {
                apk?.delete()
                return@registerForActivityResult
            }
            val saved = runCatching {
                val output = contentResolver.openOutputStream(outputUri)
                    ?: error(getString(R.string.ui_error_create_apk_file))
                output.use { destination -> apk.inputStream().use { it.copyTo(destination) } }
                installRadioPlugin(outputUri)
            }
            apk.delete()
            saved.onFailure { error ->
                Log.e("IvanAI.Plugins", "Could not save extracted plugin APK", error)
                Toast.makeText(
                    this,
                    getString(R.string.ui_error_prepare_apk, error.localizedMessage ?: error.javaClass.simpleName),
                    Toast.LENGTH_LONG
                ).show()
            }
        }


    // Notes import/export launchers are appended after existing launchers to preserve ActivityResultRegistry order.
    private var onNotesPackageImported: ((com.ivan.ai.plugins.notes.NotesPackage) -> Unit)? = null
    private val notesPackagePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val callback = onNotesPackageImported
            onNotesPackageImported = null
            if (uri != null && callback != null) {
                val result = runCatching {
                    val bytes = java.io.ByteArrayOutputStream()
                    val input = contentResolver.openInputStream(uri)
                        ?: error(getString(R.string.ui_error_open_notes_json))
                    input.use { stream ->
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= com.ivan.ai.plugins.notes.NotesPackage.MAX_PACKAGE_BYTES) {
                                getString(R.string.ui_error_notes_json_too_large)
                            }
                            bytes.write(buffer, 0, count)
                        }
                    }
                    com.ivan.ai.plugins.notes.NotesPackage.parse(bytes.toString(Charsets.UTF_8.name()))
                }
                result.onSuccess(callback).onFailure { error ->
                    Log.e("IvanAI.Notes", "NOTES_PACKAGE_IMPORT_FAILED", error)
                    Toast.makeText(
                        this,
                        getString(R.string.plugin_notes_import_failed, error.message ?: error.javaClass.simpleName),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

    private var pendingNotesPackageJson: String? = null
    private val notesPackageSaver =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val json = pendingNotesPackageJson
            pendingNotesPackageJson = null
            if (uri == null || json == null) return@registerForActivityResult
            val saved = runCatching {
                val output = contentResolver.openOutputStream(uri)
                    ?: error(getString(R.string.ui_error_create_notes_json))
                output.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            }
            Toast.makeText(
                this,
                if (saved.isSuccess) R.string.plugin_notes_export_saved else R.string.plugin_notes_export_failed,
                Toast.LENGTH_LONG
            ).show()
            saved.exceptionOrNull()?.let { Log.e("IvanAI.Notes", "NOTES_PACKAGE_EXPORT_FAILED", it) }
        }


    // Registered after the existing launchers to preserve ActivityResultRegistry ordering.
    private var pendingRadioTrackUrl: String? = null
    private var pendingRadioTrackName: String = "ivan-radio-track"
    private val radioTrackDownloadExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
        Thread(task, "Ivan-Radio-TrackDownload").apply { isDaemon = true }
    }
    private val radioTrackSaver =
        registerForActivityResult(ActivityResultContracts.CreateDocument("audio/*")) { destinationUri ->
            val sourceUrl = pendingRadioTrackUrl
            val fileName = pendingRadioTrackName
            pendingRadioTrackUrl = null
            if (destinationUri == null || sourceUrl.isNullOrBlank()) return@registerForActivityResult
            radioTrackDownloadExecutor.execute {
                val result = runCatching { downloadRadioTrackToUri(sourceUrl, destinationUri) }
                runOnUiThread {
                    val message = result.fold(
                        onSuccess = { "Трек сохранён: $fileName" },
                        onFailure = { "Не удалось скачать трек: ${it.localizedMessage ?: it.javaClass.simpleName}" }
                    )
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    result.exceptionOrNull()?.let { Log.e("IvanAI.Radio", "TRACK_DOWNLOAD_FAILED", it) }
                }
            }
        }

    private fun startRadioTrackSave(query: String) {
        val trackQuery = query.trim()
        if (trackQuery.isBlank()) {
            Toast.makeText(this, "Нет названия текущей композиции.", Toast.LENGTH_LONG).show()
            return
        }
        val snapshot = RadioPlaybackState.current()
        val station = runCatching {
            RadioStationStore(this).all().firstOrNull { it.name.equals(snapshot.stationName, ignoreCase = true) }
        }.getOrNull()
        if (station == null) {
            Toast.makeText(this, "Не удалось определить текущую радиостанцию.", Toast.LENGTH_LONG).show()
            return
        }
        if (station.metadataSource != MetadataSource.ICECAST_JSON &&
            station.metadataSource != MetadataSource.SHOUTCAST_JSON
        ) {
            Toast.makeText(this, "Станция не предоставляет JSON-источник прямых файлов композиций.", Toast.LENGTH_LONG).show()
            return
        }
        val metadataUrl = station.metadataUrl ?: RadioMetadataDefaults.metadataUrl(station.streamUrl)
        if (metadataUrl.isNullOrBlank()) {
            Toast.makeText(this, "У станции нет источника прямой ссылки на аудиофайл. Поток радио скачать как трек нельзя.", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Проверяю наличие прямого аудиофайла…", Toast.LENGTH_SHORT).show()
        radioTrackDownloadExecutor.execute {
            val result = runCatching { findRadioTrackDownloadUrl(metadataUrl, trackQuery) }
            runOnUiThread {
                val directUrl = result.getOrNull()
                if (directUrl.isNullOrBlank()) {
                    val reason = result.exceptionOrNull()?.localizedMessage
                    Toast.makeText(
                        this,
                        reason ?: "Источник станции не предоставил прямую ссылку на файл этой композиции.",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    pendingRadioTrackUrl = directUrl
                    pendingRadioTrackName = radioTrackFileName(trackQuery, directUrl)
                    runCatching { radioTrackSaver.launch(pendingRadioTrackName) }
                        .onFailure { error ->
                            pendingRadioTrackUrl = null
                            Toast.makeText(this, "Не удалось открыть сохранение файла: ${error.localizedMessage ?: error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
                        }
                }
            }
        }
    }

    private fun findRadioTrackDownloadUrl(metadataUrl: String, query: String): String {
        var current = validateRadioHttpsUrl(metadataUrl)
        var redirects = 0
        while (true) {
            val connection = (java.net.URL(current).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = RADIO_TRACK_CONNECT_TIMEOUT_MS
                readTimeout = RADIO_TRACK_READ_TIMEOUT_MS
                requestMethod = "GET"
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "IvanAI-Radio/1.4")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Cache-Control", "no-cache")
            }
            try {
                val code = connection.responseCode
                if (code in RADIO_REDIRECT_CODES) {
                    if (++redirects > RADIO_TRACK_MAX_REDIRECTS) error("Слишком много перенаправлений JSON-метаданных.")
                    val location = connection.getHeaderField("Location")
                        ?: error("JSON metadata redirect has no Location")
                    current = validateRadioHttpsUrl(java.net.URL(java.net.URL(current), location).toExternalForm())
                    continue
                }
                check(code == 200) { "JSON metadata expected HTTP 200, got $code" }
                val body = connection.inputStream.use { input ->
                    val output = StringBuilder()
                    val buffer = ByteArray(2048)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        check(output.length + count <= RADIO_METADATA_MAX_CHARS) { "JSON metadata response exceeds limit" }
                        output.append(String(buffer, 0, count, Charsets.UTF_8))
                    }
                    output.toString()
                }
                val root = org.json.JSONObject(body)
                return findDownloadUrlInJson(root, query)
                    ?: error("Источник станции не предоставил прямую ссылку на аудиофайл композиции «$query».")
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun findDownloadUrlInJson(
        value: Any?,
        query: String,
        parentTrackMatches: Boolean = true
    ): String? {
        return when (value) {
            is org.json.JSONObject -> {
                val keys = value.keys()
                val names = mutableListOf<String>()
                while (keys.hasNext()) names += keys.next()
                val trackKeys = setOf("title", "track", "song", "artist", "creator", "performer", "currently_playing", "now_playing")
                val trackText = names.filter { it.lowercase() in trackKeys }
                    .mapNotNull { value.opt(it) as? String }.joinToString(" ")
                val queryParts = query.split(Regex("\\s[-–—]\\s"))
                    .map { it.lowercase().filter(Char::isLetterOrDigit) }.filter { it.length >= 3 }
                val normalizedTrack = trackText.lowercase().filter(Char::isLetterOrDigit)
                val matchesTrack = if (normalizedTrack.isBlank()) parentTrackMatches
                    else queryParts.any { part -> normalizedTrack.contains(part) || part.contains(normalizedTrack) }
                val downloadKeys = setOf("download_url", "downloadurl", "download", "file_url", "fileurl", "direct_url", "directurl")
                val direct = if (matchesTrack) names.firstNotNullOfOrNull { key ->
                    val candidate = value.opt(key) as? String
                    if (key.lowercase() in downloadKeys && !candidate.isNullOrBlank()) {
                        runCatching { validateRadioHttpsUrl(candidate) }.getOrNull()
                    } else null
                } else null
                direct ?: names.firstNotNullOfOrNull { key ->
                    findDownloadUrlInJson(value.opt(key), query, matchesTrack)
                }
            }
            is org.json.JSONArray -> {
                for (index in 0 until value.length()) {
                    val found = findDownloadUrlInJson(value.opt(index), query, parentTrackMatches)
                    if (found != null) return found
                }
                null
            }
            else -> null
        }
    }

    private fun downloadRadioTrackToUri(sourceUrl: String, destinationUri: Uri) {
        val tempFile = File(cacheDir, "ivan-radio-track-${System.nanoTime()}.tmp")
        var connection: java.net.HttpURLConnection? = null
        try {
            var current = validateRadioHttpsUrl(sourceUrl)
            var redirects = 0
            while (true) {
                val next = (java.net.URL(current).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = RADIO_TRACK_CONNECT_TIMEOUT_MS
                    readTimeout = RADIO_TRACK_READ_TIMEOUT_MS
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "IvanAI-Radio/1.4")
                    setRequestProperty("Accept", "audio/*, application/octet-stream, */*")
                }
                val code = next.responseCode
                if (code in RADIO_REDIRECT_CODES) {
                    if (++redirects > RADIO_TRACK_MAX_REDIRECTS) {
                        next.disconnect()
                        error("Слишком много перенаправлений при скачивании трека.")
                    }
                    val location = next.getHeaderField("Location")
                    next.disconnect()
                    if (location.isNullOrBlank()) error("Сервер перенаправления не передал Location.")
                    current = validateRadioHttpsUrl(java.net.URL(java.net.URL(current), location).toExternalForm())
                    continue
                }
                connection = next
                check(code in 200..299) { "Сервер вернул HTTP $code ${next.responseMessage.orEmpty()}".trim() }
                break
            }

            val activeConnection = connection ?: error("Не удалось открыть прямую ссылку на аудиофайл.")
            val contentType = activeConnection.contentType.orEmpty().substringBefore(';').trim().lowercase()
            check(contentType.startsWith("audio/") || contentType == "application/octet-stream" ||
                contentType == "binary/octet-stream"
            ) { "Ссылка вернула не аудиофайл (Content-Type: ${contentType.ifBlank { "не указан" }})." }
            val contentLength = activeConnection.contentLengthLong
            check(contentLength < 0L || contentLength <= RADIO_TRACK_DOWNLOAD_MAX_BYTES) {
                "Аудиофайл превышает лимит 100 МБ."
            }

            var prefix = ByteArray(0)
            var total = 0L
            java.io.FileOutputStream(tempFile).use { output ->
                activeConnection.inputStream.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= RADIO_TRACK_DOWNLOAD_MAX_BYTES) { "Аудиофайл превышает лимит 100 МБ." }
                        if (prefix.size < 16) {
                            val needed = minOf(16 - prefix.size, count)
                            prefix += buffer.copyOfRange(0, needed)
                        }
                        output.write(buffer, 0, count)
                    }
                }
            }
            check(total > 0L && hasRadioAudioSignature(prefix)) {
                "Полученный файл не прошёл проверку аудиоформата."
            }
            check(contentLength < 0L || total == contentLength) { "Загрузка аудиофайла завершилась не полностью." }
            val destination = contentResolver.openOutputStream(destinationUri, "w")
                ?: error("Не удалось открыть выбранное место сохранения.")
            destination.use { output -> tempFile.inputStream().use { input -> input.copyTo(output) } }
        } finally {
            connection?.disconnect()
            tempFile.delete()
        }
    }

    private fun hasRadioAudioSignature(bytes: ByteArray): Boolean {
        fun ascii(value: String, offset: Int = 0): Boolean {
            val expected = value.toByteArray(Charsets.US_ASCII)
            return bytes.size >= offset + expected.size &&
                expected.indices.all { bytes[offset + it] == expected[it] }
        }
        if (ascii("ID3") || ascii("fLaC") || ascii("OggS") || ascii("ADIF") || ascii("MAC ")) return true
        if (ascii("RIFF") && ascii("WAVE", 8)) return true
        if (ascii("FORM") && (ascii("AIFF", 8) || ascii("AIFC", 8))) return true
        if (ascii("ftyp", 4)) return true
        return bytes.size >= 2 && bytes[0] == 0xFF.toByte() &&
            ((bytes[1].toInt() and 0xE0) == 0xE0 || (bytes[1].toInt() and 0xF6) == 0xF0)
    }

    private fun validateRadioHttpsUrl(value: String): String {
        val uri = runCatching { java.net.URI(value.trim()) }.getOrNull()
            ?: error("Некорректный HTTPS URL.")
        check(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
            "Ссылка на аудиофайл и все перенаправления должны оставаться HTTPS."
        }
        return uri.toASCIIString()
    }

    private fun radioTrackFileName(query: String, url: String): String {
        val safe = query.replace(Regex("[^A-Za-zА-Яа-яЁё0-9 _.-]"), "_")
            .replace(Regex("\\s+"), " ").trim().trim('.', ' ')
            .take(80).ifBlank { "ivan-radio-track" }
        val extension = runCatching { java.net.URI(url).path.substringAfterLast('.', "") }
            .getOrNull()?.lowercase()?.takeIf { it in setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma") }
            ?: "mp3"
        return "$safe.$extension"
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        handlePickerRequest(intent)
        updateLanguageButtons()

        binding.btnStartOverlay.setOnClickListener {
            if (Settings.canDrawOverlays(this)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                ) {
                    requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
                } else {
                    startOverlayService()
                }
            } else {
                val permissionIntent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(permissionIntent)
            }
        }

        binding.btnStopOverlay.setOnClickListener {
            stopService(Intent(this, OverlayForegroundService::class.java))
        }

        binding.btnModel.setOnClickListener {
            startActivity(Intent(this, ModelActivity::class.java))
        }

        binding.btnUserGuide.setOnClickListener { showUserGuide() }

        binding.btnPlugins.setOnClickListener { showPluginManager() }
        if (consumeRadioWindowLaunchRequest()) {
            binding.root.post { if (!isFinishing && !isDestroyed) showRadioWindow() }
        }

        binding.btnLanguageRussian.setOnClickListener { changeLanguage("ru") }
        binding.btnLanguageEnglish.setOnClickListener { changeLanguage("en") }
    }

    private fun showRadioWindow() {
        if (radioFullscreenPending || isFinishing || isDestroyed) return
        radioFullscreenPending = true

        fun restoreOverlay() {
            runCatching {
                startService(Intent(this, OverlayForegroundService::class.java).apply {
                    action = OverlayForegroundService.ACTION_RESTORE_HANDLE_AFTER_FULLSCREEN
                })
            }.onFailure { error ->
                Log.w("IvanAI.Radio", "FULLSCREEN_OVERLAY_RESTORE_FAILED", error)
            }
        }

        runCatching {
            startService(Intent(this, OverlayForegroundService::class.java).apply {
                action = OverlayForegroundService.ACTION_HIDE_HANDLE_FOR_FULLSCREEN
            })
        }.onFailure { error ->
            Log.w("IvanAI.Radio", "FULLSCREEN_OVERLAY_HIDE_FAILED", error)
        }

        val decor = window.decorView
        fun failOpen(error: Throwable) {
            radioFullscreenPending = false
            Log.e("IvanAI.Radio", "FULLSCREEN_DIALOG_OPEN_FAILED", error)
            restoreOverlay()
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(
                    this,
                    getString(R.string.ui_error_open_radio_fullscreen, error.localizedMessage ?: error.javaClass.simpleName),
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        // A valid Activity token exists only after the decor view is attached.
        // Retry briefly instead of asking WindowManager to add a window with a null token.
        fun attemptOpen(attempt: Int) {
            if (isFinishing || isDestroyed) {
                radioFullscreenPending = false
                restoreOverlay()
                return
            }
            if (!decor.isAttachedToWindow || decor.windowToken == null) {
                if (attempt < 12) {
                    decor.postDelayed({ attemptOpen(attempt + 1) }, 50L)
                } else {
                    failOpen(IllegalStateException("Activity window is not attached; no window token"))
                }
                return
            }

            try {
                RadioDialog(
                    this,
                    onImportStationPack = { onImported ->
                        onRadioStationsImported = onImported
                        runCatching {
                            radioStationPackPicker.launch(arrayOf("application/json", "text/*", "application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*"))
                        }.onFailure { error ->
                            onRadioStationsImported = null
                            onImported(Result.failure(error))
                        }
                    },
                    onDownloadTrack = { query -> startRadioTrackSave(query) }
                ).show(fullscreen = true, onFullscreenDismiss = {
                    radioFullscreenPending = false
                    restoreOverlay()
                })
            } catch (error: android.view.WindowManager.BadTokenException) {
                // Overlay-originated launches can race Activity window attachment.
                // Never let a stale/invalid token terminate MainActivity or the chat.
                failOpen(error)
            } catch (error: RuntimeException) {
                failOpen(error)
            }
        }

        // Let the overlay service suppress its surfaces before attaching the Activity dialog.
        decor.postDelayed({ attemptOpen(0) }, 120L)
    }

    private fun showPluginManager() {
        PluginManagerDialog(
            this,
            onPngReady = { png ->
                pendingPluginPng = png
                pluginPngSaver.launch("ivan-schema.png")
            },
            onImportPluginPackage = { onImported ->
                onPluginPackageImported = onImported
                pluginPackagePicker.launch(arrayOf("application/json", "text/*", "application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*"))
            },
            onInstallRadioPlugin = {
                radioPluginPicker.launch(
                    arrayOf(
                        "application/vnd.android.package-archive",
                        "application/zip",
                        "application/x-zip-compressed",
                        "*/*"
                    )
                )
            },
            onImportRadioStations = { onImported ->
                onRadioStationsImported = onImported
                runCatching {
                    radioStationPackPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                }.onFailure { error ->
                    onRadioStationsImported = null
                    onImported(Result.failure(error))
                }
            },
            onImportNotesPackage = { onImported ->
                onNotesPackageImported = onImported
                notesPackagePicker.launch(arrayOf("application/json", "text/*", "application/octet-stream", "*/*"))
            },
            onExportNotesPackage = { json ->
                pendingNotesPackageJson = json
                notesPackageSaver.launch("ivan-notes.json")
            }
        ).show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val openRadioWindow = intent.getBooleanExtra(EXTRA_OPEN_RADIO_WINDOW, false)
        if (openRadioWindow) intent.removeExtra(EXTRA_OPEN_RADIO_WINDOW)
        if (intent.action == OverlayImportContract.ACTION_CAPTURE_IMAGE) {
            Log.i("IvanAI.Camera", "onNewIntent received ACTION_CAPTURE_IMAGE; action=${intent.action}")
        }
        setIntent(intent)
        handlePickerRequest(intent)
        if (openRadioWindow) showRadioWindow()
    }

    /**
     * The radio-window extra is a one-shot navigation request, not persistent Activity state.
     * Consume it before opening the dialog so recreate() cannot reopen a dialog the user closed.
     */
    private fun consumeRadioWindowLaunchRequest(): Boolean {
        val shouldOpen = intent?.getBooleanExtra(EXTRA_OPEN_RADIO_WINDOW, false) == true
        if (shouldOpen) intent?.removeExtra(EXTRA_OPEN_RADIO_WINDOW)
        return shouldOpen
    }

    private fun handlePickerRequest(intent: Intent?) {
        when (intent?.action) {
            OverlayImportContract.ACTION_PICK_DOCUMENT -> documentPicker.launch(arrayOf("*/*"))
            OverlayImportContract.ACTION_PICK_ACTIVATION -> activationPicker.launch(arrayOf("*/*"))
            OverlayImportContract.ACTION_CAPTURE_IMAGE -> launchCameraCapture()
        }
    }

    private fun launchCameraCapture() {
        Log.i("IvanAI.Camera", "CAMERA_ACTIVITY_START: launching CameraCaptureActivity")
        cameraScreen.launch(Intent(this, CameraCaptureActivity::class.java))
    }

    private fun importRadioStationPack(uri: Uri): Int {
        require(uri.scheme.equals("content", ignoreCase = true) || uri.scheme.equals("file", ignoreCase = true)) {
            getString(R.string.ui_error_unsupported_uri)
        }
        val bytes = contentResolver.openInputStream(uri)?.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                require(total <= 2 * 1024 * 1024) {
                    getString(R.string.ui_error_radio_pack_too_large)
                }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: error(getString(R.string.ui_error_open_selected_file))
        val json = RadioStationStore.decodeImportPayload(bytes)
        val count = RadioStationStore(this).importJson(json)
        Toast.makeText(this, getString(R.string.ui_radio_stations_imported, count), Toast.LENGTH_LONG).show()
        Log.i("IvanAI.Radio", "STATION_PACK_IMPORTED: count=$count; uri=$uri")
        return count
    }

    private fun handleRadioPluginFile(uri: Uri) {
        val displayName = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("")
        val mimeType = runCatching { contentResolver.getType(uri) }.getOrNull()
        when {
            displayName.endsWith(".apk", ignoreCase = true) ||
                mimeType == "application/vnd.android.package-archive" -> installRadioPlugin(uri)
            displayName.endsWith(".zip", ignoreCase = true) ||
                mimeType == "application/zip" ||
                mimeType == "application/x-zip-compressed" -> extractRadioPluginArchive(uri)
            else -> Toast.makeText(
                this,
                getString(R.string.ui_error_choose_radio_plugin_file),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    /** Reads ZIP entries as a stream; archive paths are never extracted to disk. */
    private fun extractRadioPluginArchive(uri: Uri) {
        val extracted = File(cacheDir, "radio-plugin-${System.currentTimeMillis()}.apk")
        val result = runCatching {
            val input = contentResolver.openInputStream(uri)
                ?: error(getString(R.string.ui_error_open_zip))
            var apkFound = false
            var entryCount = 0
            input.use { raw ->
                ZipInputStream(raw).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        entryCount++
                        require(entryCount <= 256) { getString(R.string.ui_error_zip_too_many_files) }
                        val safeName = entry.name.replace('\\', '/')
                        require(!safeName.startsWith("/") && !safeName.split('/').any { it == ".." }) {
                            getString(R.string.ui_error_zip_unsafe_path)
                        }
                        if (!entry.isDirectory && safeName.substringAfterLast('/').endsWith(".apk", ignoreCase = true)) {
                            require(!apkFound) { getString(R.string.ui_error_zip_multiple_apks) }
                            apkFound = true
                            var total = 0L
                            BufferedOutputStream(extracted.outputStream()).use { output ->
                                val buffer = ByteArray(16 * 1024)
                                while (true) {
                                    val count = zip.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    require(total <= 100L * 1024L * 1024L) {
                                        getString(R.string.ui_error_apk_too_large)
                                    }
                                    output.write(buffer, 0, count)
                                }
                            }
                        }
                        zip.closeEntry()
                    }
                }
            }
            require(apkFound && extracted.isFile && extracted.length() > 0L) {
                getString(R.string.ui_error_zip_no_apk)
            }
        }
        result.onSuccess {
            pendingRadioPluginApk?.delete()
            pendingRadioPluginApk = extracted
            Toast.makeText(this, getString(R.string.ui_radio_apk_extracted), Toast.LENGTH_LONG).show()
            extractedRadioPluginSaver.launch("ivan-radio-plugin.apk")
        }.onFailure { error ->
            extracted.delete()
            Log.e("IvanAI.Plugins", "Radio plugin ZIP import failed", error)
            Toast.makeText(
                this,
                getString(R.string.ui_error_open_zip_details, error.localizedMessage ?: error.javaClass.simpleName),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun installRadioPlugin(uri: Uri) {
        runCatching {
            val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = uri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(installIntent)
        }.onFailure { error ->
            Log.e("IvanAI.Plugins", "Radio plugin APK installer could not be opened", error)
            Toast.makeText(
                this,
                getString(R.string.ui_error_open_apk_installer, error.localizedMessage ?: error.javaClass.simpleName),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun restoreOverlayPanel() {
        runCatching {
            ContextCompat.startForegroundService(
                this,
                Intent(this, OverlayForegroundService::class.java).apply {
                    action = OverlayImportContract.ACTION_RESTORE_PANEL
                }
            )
        }.onFailure { error ->
            Log.e("IvanAI.Attachments", "OVERLAY_RESTORE_FAILED", error)
        }
    }

    private fun forwardImportedUri(
        uri: Uri?,
        isActivation: Boolean,
        openChatAfterImport: Boolean = false
    ) {
        if (uri == null) {
            Log.i("IvanAI.Attachments", "PICKER_CANCELLED: restoring overlay panel")
            restoreOverlayPanel()
            return
        }
        Log.i("IvanAI.Camera", "CAMERA_IMPORT_FORWARD: uri=$uri; openChat=$openChatAfterImport")
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val importIntent = Intent(this, OverlayForegroundService::class.java).apply {
            action = OverlayImportContract.ACTION_IMPORT_URI
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(OverlayImportContract.EXTRA_IS_ACTIVATION, isActivation)
            putExtra(OverlayImportContract.EXTRA_OPEN_CHAT_AFTER_IMPORT, openChatAfterImport)
        }
        ContextCompat.startForegroundService(this, importIntent)
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized) {
            binding.overlayStatus.text = if (Settings.canDrawOverlays(this)) {
                getString(R.string.overlay_permission_granted)
            } else {
                getString(R.string.overlay_permission_required)
            }
        }
    }

    private fun showUserGuide() {
        val guideText = TextView(this).apply {
            text = getString(R.string.model_guide_body)
            textSize = 14f
            setTextColor(Color.rgb(35, 45, 58))
            setPadding(dp(20), dp(12), dp(20), dp(16))
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        val scroll = ScrollView(this).apply {
            addView(guideText, android.widget.FrameLayout.LayoutParams(-1, -2))
            isFillViewport = true
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.user_guide_button)
            .setView(scroll)
            .setPositiveButton(R.string.guide_close, null)
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun changeLanguage(language: String) {
        if (AppLanguage.setLanguage(this, language)) {
            // A language recreation destroys any Activity-owned fullscreen dialog.
            // Clear any stale launch request and restore the overlay before recreating.
            intent?.removeExtra(EXTRA_OPEN_RADIO_WINDOW)
            radioFullscreenPending = false
            sendBroadcast(Intent(OverlayForegroundService.ACTION_LANGUAGE_CHANGED).setPackage(packageName))
            recreate()
        }
    }

    private fun updateLanguageButtons() {
        val selected = AppLanguage.current(this)
        binding.btnLanguageRussian.background = getDrawable(
            if (selected == "ru") R.drawable.bg_main_button_start else R.drawable.bg_main_button_pause
        )
        binding.btnLanguageEnglish.background = getDrawable(
            if (selected == "en") R.drawable.bg_main_button_start else R.drawable.bg_main_button_pause
        )
        binding.btnLanguageRussian.backgroundTintList = null
        binding.btnLanguageEnglish.backgroundTintList = null
    }

    companion object {
        const val EXTRA_OPEN_RADIO_WINDOW = "com.ivan.ai.extra.OPEN_RADIO_WINDOW"
        private const val RADIO_TRACK_DOWNLOAD_MAX_BYTES = 100L * 1024L * 1024L
        private const val RADIO_TRACK_CONNECT_TIMEOUT_MS = 15_000
        private const val RADIO_TRACK_READ_TIMEOUT_MS = 20_000
        private const val RADIO_TRACK_MAX_REDIRECTS = 8
        private const val RADIO_METADATA_MAX_CHARS = 64 * 1024
        private val RADIO_REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }

    private fun startOverlayService() {
        ContextCompat.startForegroundService(
            this,
            Intent(this, OverlayForegroundService::class.java)
        )
    }
}
