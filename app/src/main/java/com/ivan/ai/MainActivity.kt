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
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.Executors
import java.io.File
import java.util.zip.ZipInputStream
import com.ivan.ai.databinding.ActivityMainBinding
import com.ivan.ai.service.OverlayForegroundService
import com.ivan.ai.service.OverlayImportContract
import com.ivan.ai.plugins.ui.PluginManagerDialog
import com.ivan.ai.plugins.radio.RadioAudioFileValidator
import com.ivan.ai.plugins.radio.RadioStationStore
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
    private var pendingRadioTrackUrl: String? = null
    private var pendingRadioTrackSearchQuery: String? = null
    private val radioTrackSaver = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/*")) { uri ->
        val sourceUrl = pendingRadioTrackUrl
        val searchQuery = pendingRadioTrackSearchQuery.orEmpty()
        pendingRadioTrackUrl = null
        pendingRadioTrackSearchQuery = null
        if (uri == null || sourceUrl == null) return@registerForActivityResult
        radioTrackDownloadExecutor.execute {
            val result = runCatching {
                downloadRadioTrackToUri(sourceUrl, uri)
            }
            runOnUiThread {
                if (result.isSuccess) {
                    Toast.makeText(this, "Трек сохранён", Toast.LENGTH_LONG).show()
                } else {
                    runCatching { contentResolver.delete(uri, null, null) }
                    val errorMessage = result.exceptionOrNull()?.localizedMessage ?: "ошибка"
                    Log.e("IvanAI.Radio", "TRACK_DOWNLOAD_FAILED", result.exceptionOrNull())
                    if (!isFinishing && !isDestroyed) {
                        AlertDialog.Builder(this)
                            .setTitle("Не удалось скачать трек")
                            .setMessage("$errorMessage\nОткрыть поиск этой композиции в браузере?")
                            .setNegativeButton("Отмена", null)
                            .setPositiveButton("Найти") { _, _ ->
                                openRadioTrackSearch(searchQuery)
                            }
                            .show()
                    } else {
                        Toast.makeText(this, "Не удалось скачать трек: $errorMessage", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    /** Browser URL fallback works on Huawei/Android builds without a SEARCH intent handler. */
    private fun openRadioTrackSearch(query: String) {
        if (query.isBlank()) {
            Toast.makeText(this, "Название композиции не получено от станции", Toast.LENGTH_SHORT).show()
            return
        }
        val urls = listOf(
            "https://yandex.ru/search/?text=${Uri.encode(query)}",
            "https://www.google.com/search?q=${Uri.encode(query)}"
        )
        for (url in urls) {
            if (runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isSuccess) return
        }
        Toast.makeText(this, "Не удалось открыть браузер для поиска", Toast.LENGTH_LONG).show()
    }

    private fun startRadioTrackSave(url: String, suggestedName: String) {
        val uri = runCatching { URI(url) }.getOrNull()
        if (uri == null || !uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.userInfo != null) {
            Toast.makeText(this, "Некорректная ссылка на аудиофайл", Toast.LENGTH_LONG).show()
            return
        }
        pendingRadioTrackUrl = uri.toASCIIString()
        pendingRadioTrackSearchQuery = suggestedName
        val safeName = suggestedName.replace(Regex("[^A-Za-z0-9А-Яа-яЁё _.-]"), "_")
            .trim().take(80).ifBlank { "ivan-radio-track" }
        val extension = uri.path.orEmpty()
            .substringAfterLast('/', "")
            .substringAfterLast('.', "")
            .lowercase()
            .takeIf { it in setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "wma", "webm") }
        val fileName = if (extension != null) "$safeName.$extension" else safeName
        radioTrackSaver.launch(fileName)
    }

    private fun downloadRadioTrackToUri(source: String, destination: Uri) {
        val sourceUri = URI(source)
        check(sourceUri.scheme.equals("https", true) && !sourceUri.host.isNullOrBlank() && sourceUri.userInfo == null) {
            "Разрешены только HTTPS-ссылки"
        }
        var current = sourceUri.toASCIIString()
        var redirects = 0
        val deadlineNanos = System.nanoTime() + RADIO_TRACK_DOWNLOAD_TIMEOUT_MS * 1_000_000L
        while (true) {
            val remainingMs = ((deadlineNanos - System.nanoTime()) / 1_000_000L).toInt()
            check(remainingMs > 0) { "Превышено время скачивания трека" }
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = minOf(10000, remainingMs)
                readTimeout = minOf(15000, remainingMs)
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", "IvanAI-Radio/1.3")
                setRequestProperty("Accept", "audio/*")
            }
            try {
                val code = connection.responseCode
                if (code in setOf(301, 302, 303, 307, 308)) {
                    check(++redirects <= 5) { "Слишком много перенаправлений" }
                    val location = connection.getHeaderField("Location") ?: error("Нет адреса перенаправления")
                    val next = URI(URL(URL(current), location).toExternalForm())
                    check(next.scheme.equals("https", true) && !next.host.isNullOrBlank() && next.userInfo == null) {
                        "Разрешены только HTTPS-ссылки"
                    }
                    current = next.toASCIIString()
                    continue
                }
                check(code == HttpURLConnection.HTTP_OK) { "Ожидался полный файл (HTTP 200), сервер вернул HTTP $code" }
                val mime = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
                val length = connection.contentLengthLong
                check(length != 0L && length <= RADIO_TRACK_DOWNLOAD_MAX_BYTES) { "Пустой файл или размер больше 100 МБ" }
                java.io.BufferedInputStream(connection.inputStream).use { input ->
                    input.mark(32)
                    val prefix = ByteArray(16)
                    var prefixSize = 0
                    while (prefixSize < prefix.size) {
                        val count = input.read(prefix, prefixSize, prefix.size - prefixSize)
                        if (count < 0) break
                        prefixSize += count
                    }
                    input.reset()
                    check(RadioAudioFileValidator.isSupported(mime, prefix.copyOf(prefixSize))) {
                        "Источник вернул не подтверждённый аудиофайл (${mime.ifBlank { "тип не указан" }})"
                    }
                    val output = contentResolver.openOutputStream(destination)
                        ?: error("Не удалось открыть файл для сохранения")
                    output.use { out ->
                        val buffer = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val readRemainingMs = ((deadlineNanos - System.nanoTime()) / 1_000_000L).toInt()
                            check(readRemainingMs > 0) { "Превышено время скачивания трека" }
                            connection.readTimeout = minOf(15000, readRemainingMs)
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            check(total <= RADIO_TRACK_DOWNLOAD_MAX_BYTES) { "Файл больше 100 МБ" }
                            out.write(buffer, 0, count)
                        }
                        check(total > 0L) { "Сервер вернул пустой файл" }
                        check(length < 0L || total == length) {
                            "Скачан не весь файл: ожидалось $length байт, получено $total"
                        }
                    }
                }
                return
            } finally {
                connection.disconnect()
            }
        }
    }

    private val radioTrackDownloadExecutor = Executors.newSingleThreadExecutor()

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

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingRadioTrackUrl = savedInstanceState?.getString(STATE_PENDING_RADIO_TRACK_URL)
        pendingRadioTrackSearchQuery = savedInstanceState?.getString(STATE_PENDING_RADIO_TRACK_SEARCH_QUERY)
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
                RadioDialog(this, { onImported ->
                    onRadioStationsImported = onImported
                    runCatching {
                        radioStationPackPicker.launch(arrayOf("application/json", "text/*", "application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*"))
                    }.onFailure { error ->
                        onRadioStationsImported = null
                        onImported(Result.failure(error))
                    }
                }, { url, name -> startRadioTrackSave(url, name) }).show(fullscreen = true, onFullscreenDismiss = {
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

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_PENDING_RADIO_TRACK_URL, pendingRadioTrackUrl)
        outState.putString(STATE_PENDING_RADIO_TRACK_SEARCH_QUERY, pendingRadioTrackSearchQuery)
        super.onSaveInstanceState(outState)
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
        private const val RADIO_TRACK_DOWNLOAD_MAX_BYTES = 100L * 1024 * 1024
        private const val RADIO_TRACK_DOWNLOAD_TIMEOUT_MS = 120_000L
        const val EXTRA_OPEN_RADIO_WINDOW = "com.ivan.ai.extra.OPEN_RADIO_WINDOW"
        private const val STATE_PENDING_RADIO_TRACK_URL = "state.pending_radio_track_url"
        private const val STATE_PENDING_RADIO_TRACK_SEARCH_QUERY = "state.pending_radio_track_search_query"
    }

    private fun startOverlayService() {
        ContextCompat.startForegroundService(
            this,
            Intent(this, OverlayForegroundService::class.java)
        )
    }
}
