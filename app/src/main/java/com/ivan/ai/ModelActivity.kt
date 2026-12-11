package com.ivan.ai

import android.app.DownloadManager
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.OpenableColumns
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.ivan.ai.llm.GemmaModelStore
import com.ivan.ai.llm.GemmaProvider
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

class ModelActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var modelFile: File
    private lateinit var statusText: TextView
    private lateinit var storageText: TextView
    private lateinit var progressText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var downloadManager: DownloadManager
    private var downloadId = -1L
    private var screenMessage: String? = null
    private var polling = false

    private val openModel = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importLocalModel(uri)
    }
    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!polling || downloadId <= 0L) return
            pollDownload()
            if (polling && downloadId > 0L) handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        modelFile = GemmaModelStore.modelFile(this)
        downloadManager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        buildScreen()
        downloadId = getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getLong(KEY_DOWNLOAD_ID, -1L)
        if (downloadId > 0L) {
            polling = true
            handler.post(pollRunnable)
        } else if (modelFile.isFile) {
            verifyAndInitialize()
        } else renderState()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        scroll.addView(content)
        setContentView(scroll)
        content.addView(TextView(this).apply {
            text = getString(R.string.model_screen_title)
            textSize = 25f
            setTextColor(0xFF142B4D.toInt())
        }, matchWidth())
        content.addView(TextView(this).apply {
            text = getString(R.string.model_size_label)
            textSize = 15f
        }, spaced())
        storageText = TextView(this).apply { textSize = 15f }
        content.addView(storageText, spaced())
        statusText = TextView(this).apply {
            textSize = 16f
            setPadding(0, dp(18), 0, dp(10))
        }
        content.addView(statusText, matchWidth())
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        content.addView(progressBar, matchWidth())
        progressText = TextView(this).apply { textSize = 13f }
        content.addView(progressText, spaced())
        addButton(content, getString(R.string.model_download_wifi)) { startModelDownload() }
        addButton(content, getString(R.string.model_choose_file)) { openModel.launch(arrayOf("*/*")) }
        addButton(content, getString(R.string.model_initialize)) { verifyAndInitialize() }
        addButton(content, getString(R.string.model_back)) { finish() }
    }

    private fun startModelDownload() {
        if (downloadId > 0L) {
            screenMessage = getString(R.string.model_status_downloading)
            renderState()
            return
        }
        if (availableBytes() < GemmaModelStore.MIN_FREE_BYTES) {
            screenMessage = getString(R.string.model_insufficient_space)
            renderState()
            return
        }
        val parent = modelFile.parentFile
        if (parent == null || (!parent.exists() && !parent.mkdirs())) {
            screenMessage = "Не удалось подготовить каталог для модели."
            renderState()
            return
        }
        try {
            if (modelFile.exists() && !modelFile.delete()) {
                error("Не удалось заменить предыдущий файл модели.")
            }
            val request = DownloadManager.Request(Uri.parse(GemmaModelStore.MODEL_URL))
                .setTitle("Gemma 4 E2B IT")
                .setDescription("Загрузка модели Ivan AI только через Wi-Fi")
                .setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI)
                .setAllowedOverMetered(false)
                .setAllowedOverRoaming(false)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, null, "models/${GemmaModelStore.MODEL_FILE_NAME}")
            downloadId = downloadManager.enqueue(request)
            getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putLong(KEY_DOWNLOAD_ID, downloadId).apply()
            screenMessage = getString(R.string.model_wifi_wait)
            polling = true
            progressBar.visibility = View.VISIBLE
            progressBar.isIndeterminate = true
            handler.post(pollRunnable)
            renderState()
        } catch (error: Exception) {
            screenMessage = "Не удалось запустить DownloadManager: ${error.message ?: "ошибка"}"
            renderState()
        }
    }

    private fun pollDownload() {
        val cursor: Cursor? = runCatching {
            downloadManager.query(DownloadManager.Query().setFilterById(downloadId))
        }.getOrNull()
        if (cursor == null) { failDownload(-1); return }
        cursor.use {
            if (!it.moveToFirst()) { failDownload(-1); return }
            val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            when (status) {
                DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED -> {
                    progressBar.visibility = View.VISIBLE
                    if (total > 0L) {
                        progressBar.isIndeterminate = false
                        progressBar.progress = ((done * 100L) / total).toInt().coerceIn(0, 100)
                        progressText.text = getString(R.string.model_progress, progressBar.progress, formatBytes(done), formatBytes(total))
                    } else {
                        progressBar.isIndeterminate = true
                        progressText.text = getString(R.string.model_wifi_wait)
                    }
                    screenMessage = if (status == DownloadManager.STATUS_PAUSED) "DownloadManager ожидает Wi-Fi или возобновления сети."
                    else getString(R.string.model_status_downloading)
                    renderState()
                }
                DownloadManager.STATUS_SUCCESSFUL -> {
                    polling = false
                    handler.removeCallbacks(pollRunnable)
                    downloadId = -1L
                    getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().remove(KEY_DOWNLOAD_ID).apply()
                    verifyAndInitialize()
                }
                DownloadManager.STATUS_FAILED -> failDownload(it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
            }
        }
    }

    private fun failDownload(reason: Int) {
        polling = false
        handler.removeCallbacks(pollRunnable)
        downloadId = -1L
        getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().remove(KEY_DOWNLOAD_ID).apply()
        modelFile.delete()
        screenMessage = getString(R.string.model_download_failed, reason)
        progressBar.visibility = View.GONE
        renderState()
    }

    private fun importLocalModel(uri: Uri) {
        val name = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else null
        }
        if (name.isNullOrBlank() || !name.endsWith(".litertlm", true)) {
            screenMessage = "Выберите файл с расширением .litertlm."
            renderState()
            return
        }
        if (availableBytes() < GemmaModelStore.MIN_FREE_BYTES) {
            screenMessage = getString(R.string.model_insufficient_space)
            renderState()
            return
        }
        screenMessage = getString(R.string.model_copying)
        progressBar.visibility = View.VISIBLE
        progressBar.isIndeterminate = true
        renderState()
        worker.execute {
            val temp = File(modelFile.parentFile, "${GemmaModelStore.MODEL_FILE_NAME}.part")
            try {
                val inputStream: java.io.InputStream =
                    contentResolver.openInputStream(uri) ?: error("Не удалось открыть выбранный файл.")
                val outputStream = FileOutputStream(temp)
                var copied = 0L
                try {
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val count = inputStream.read(buffer)
                        if (count < 0) break
                        outputStream.write(buffer, 0, count)
                        copied += count
                        if (copied % (16L * 1024L * 1024L) < buffer.size) {
                            val current = copied
                            runOnUiThread {
                                progressBar.isIndeterminate = false
                                progressBar.progress = ((current * 100L) / GemmaModelStore.MODEL_SIZE_BYTES).toInt().coerceIn(0, 100)
                                progressText.text = "${progressBar.progress}% · ${formatBytes(current)}"
                            }
                        }
                    }
                    outputStream.fd.sync()
                } finally {
                    runCatching { inputStream.close() }
                    runCatching { outputStream.close() }
                }
                if (!GemmaModelStore.isValid(temp)) error(getString(R.string.model_invalid_file))
                if (modelFile.exists() && !modelFile.delete()) error("Не удалось заменить предыдущий файл модели.")
                if (!temp.renameTo(modelFile)) error("Не удалось сохранить файл модели.")
                runOnUiThread { verifyAndInitialize() }
            } catch (error: Throwable) {
                temp.delete()
                runOnUiThread {
                    screenMessage = error.message ?: getString(R.string.model_invalid_file)
                    progressBar.visibility = View.GONE
                    renderState()
                }
            }
        }
    }

    private fun verifyAndInitialize() {
        if (!modelFile.isFile) {
            screenMessage = getString(R.string.model_status_not_downloaded)
            renderState()
            return
        }
        screenMessage = getString(R.string.model_status_initializing)
        progressBar.visibility = View.VISIBLE
        progressBar.isIndeterminate = true
        progressText.text = "Проверка размера и SHA-256, затем запуск LiteRT-LM…"
        renderState()
        GemmaProvider.initialize(this, modelFile) { ok, error ->
            screenMessage = if (ok) getString(R.string.model_ready_toast) else error
            progressBar.visibility = View.GONE
            progressText.text = ""
            renderState()
        }
    }

    private fun renderState() {
        val state = GemmaProvider.currentSnapshot()
        statusText.text = screenMessage ?: when (state.status) {
            GemmaProvider.Status.NOT_DOWNLOADED -> getString(R.string.model_status_not_downloaded)
            GemmaProvider.Status.INITIALIZING -> getString(R.string.model_status_initializing)
            GemmaProvider.Status.READY -> getString(R.string.model_status_ready)
            GemmaProvider.Status.ERROR -> getString(R.string.model_status_error, state.error ?: "неизвестная ошибка")
        }
        if (modelFile.isFile && state.status == GemmaProvider.Status.NOT_DOWNLOADED) {
            statusText.text = "Файл найден. Нажмите «Проверить и запустить модель»."
        }
        if (::storageText.isInitialized) storageText.text = getString(R.string.model_free_space, formatBytes(availableBytes()))
    }

    private fun availableBytes(): Long =
        runCatching { StatFs(modelFile.parentFile?.path ?: filesDir.path).availableBytes }.getOrDefault(0L)

    private fun formatBytes(bytes: Long): String =
        String.format(java.util.Locale.US, "%.2f ГБ", bytes / 1_000_000_000.0)

    private fun addButton(parent: LinearLayout, label: String, action: () -> Unit) {
        parent.addView(Button(this).apply { text = label; setOnClickListener { action() } }, spaced())
    }

    private fun matchWidth() = LinearLayout.LayoutParams(-1, -2)
    private fun spaced() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        polling = false
        handler.removeCallbacks(pollRunnable)
        super.onDestroy()
    }

    companion object {
        private const val PREFERENCES = "gemma_model_download"
        private const val KEY_DOWNLOAD_ID = "download_id"
    }
}
