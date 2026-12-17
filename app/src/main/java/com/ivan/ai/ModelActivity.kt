package com.ivan.ai

import android.animation.ValueAnimator
import android.app.DownloadManager
import android.content.Context
import android.database.Cursor
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.ivan.ai.llm.GemmaModelStore
import com.ivan.ai.llm.GemmaProvider
import java.io.File

class ModelActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var modelFile: File
    private lateinit var statusText: TextView
    private lateinit var storageText: TextView
    private lateinit var progressText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var loadingSpinner: ProgressBar
    private lateinit var heroImage: ImageView
    private lateinit var downloadManager: DownloadManager
    private var heroAnimator: ValueAnimator? = null
    private var downloadId = -1L
    private var screenMessage: String? = null
    private var polling = false

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!polling || downloadId <= 0L) return
            pollDownload()
            if (polling && downloadId > 0L) handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(7, 24, 57)
        window.navigationBarColor = Color.rgb(7, 24, 57)
        window.decorView.systemUiVisibility = 0
        modelFile = GemmaModelStore.modelFile(this)
        downloadManager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        buildScreen()
        startHeroAnimation()
        downloadId = getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getLong(KEY_DOWNLOAD_ID, -1L)
        if (downloadId > 0L) {
            polling = true
            handler.post(pollRunnable)
        } else if (modelFile.isFile) {
            verifyAndInitialize()
        } else {
            renderState()
        }
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply { setBackgroundColor(BACKGROUND) }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(24))
            setBackgroundColor(BACKGROUND)
        }
        scroll.addView(content)
        setContentView(scroll)

        heroImage = ImageView(this).apply {
            setImageResource(R.drawable.ivan_loading_hero)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Иван AI приветствует пользователя"
            adjustViewBounds = true
        }
        content.addView(heroImage, LinearLayout.LayoutParams(-1, dp(300)))

        content.addView(TextView(this).apply {
            text = "Модель Gemma 4 E2B IT"
            textSize = 23f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(8))
        }, matchWidth())

        content.addView(TextView(this).apply {
            text = "Ваш личный помощник всегда рядом"
            textSize = 14f
            setTextColor(TEAL)
            gravity = Gravity.CENTER
        }, spaced())

        content.addView(TextView(this).apply {
            text = getString(R.string.model_size_label)
            textSize = 14f
            setTextColor(TEXT_LIGHT)
        }, spaced())
        storageText = TextView(this).apply {
            textSize = 14f
            setTextColor(TEXT_LIGHT)
        }
        content.addView(storageText, spaced())

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(CARD)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.rgb(38, 111, 190))
            }
        }
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        loadingSpinner = ProgressBar(this).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(TEAL)
            visibility = View.GONE
        }
        statusRow.addView(loadingSpinner, LinearLayout.LayoutParams(dp(30), dp(30)))
        statusText = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(4), 0, dp(4))
        }
        statusRow.addView(statusText, LinearLayout.LayoutParams(0, -2, 1f))
        statusCard.addView(statusRow, matchWidth())

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(TEAL)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(42, 69, 108))
            visibility = View.GONE
        }
        statusCard.addView(progressBar, LinearLayout.LayoutParams(-1, dp(8)).apply {
            topMargin = dp(12)
        })
        progressText = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.rgb(179, 205, 235))
        }
        statusCard.addView(progressText, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
        })
        content.addView(statusCard, spaced())

        addButton(content, getString(R.string.model_download_wifi)) { startModelDownload() }
        addButton(content, getString(R.string.model_initialize)) { verifyAndInitialize() }
        addButton(content, getString(R.string.model_back)) { finish() }
    }

    private fun startHeroAnimation() {
        heroAnimator?.cancel()
        heroAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animation ->
                val phase = animation.animatedValue as Float
                heroImage.translationY = -dp(4) * phase
                val scale = 1f + 0.006f * phase
                heroImage.scaleX = scale
                heroImage.scaleY = scale
            }
            start()
        }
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
            GemmaModelStore.invalidateHashCache(modelFile)
            if (modelFile.exists() && !modelFile.delete()) {
                error("Не удалось заменить предыдущий файл модели.")
            }
            val request = DownloadManager.Request(Uri.parse(GemmaModelStore.MODEL_URL))
                .setTitle("Gemma 4 E2B IT")
                .setDescription("Загрузка модели Ivan AI через Wi-Fi или мобильную сеть")
                .setAllowedNetworkTypes(
                    DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE
                )
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(
                    this, null, "models/${GemmaModelStore.MODEL_FILE_NAME}"
                )
            downloadId = downloadManager.enqueue(request)
            getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putLong(KEY_DOWNLOAD_ID, downloadId).apply()
            screenMessage = "Загружаю модель... Пожалуйста, подождите"
            polling = true
            loadingSpinner.visibility = View.GONE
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
        if (cursor == null) {
            failDownload(-1)
            return
        }
        cursor.use {
            if (!it.moveToFirst()) {
                failDownload(-1)
                return
            }
            val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            when (status) {
                DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED -> {
                    loadingSpinner.visibility = View.GONE
                    progressBar.visibility = View.VISIBLE
                    if (total > 0L) {
                        progressBar.isIndeterminate = false
                        progressBar.progress = ((done * 100L) / total).toInt().coerceIn(0, 100)
                        progressText.text = getString(
                            R.string.model_progress, progressBar.progress, formatBytes(done), formatBytes(total)
                        )
                    } else {
                        progressBar.isIndeterminate = true
                        progressText.text = getString(R.string.model_wifi_wait)
                    }
                    screenMessage = if (status == DownloadManager.STATUS_PAUSED) {
                        "DownloadManager ожидает подключения к сети или возобновления передачи."
                    } else {
                        "Загружаю модель... Пожалуйста, подождите"
                    }
                    renderState()
                }
                DownloadManager.STATUS_SUCCESSFUL -> {
                    polling = false
                    handler.removeCallbacks(pollRunnable)
                    downloadId = -1L
                    getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                        .remove(KEY_DOWNLOAD_ID).apply()
                    verifyAndInitialize()
                }
                DownloadManager.STATUS_FAILED -> {
                    failDownload(it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
                }
            }
        }
    }

    private fun failDownload(reason: Int) {
        polling = false
        handler.removeCallbacks(pollRunnable)
        downloadId = -1L
        getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .remove(KEY_DOWNLOAD_ID).apply()
        modelFile.delete()
        screenMessage = getString(R.string.model_download_failed, reason)
        progressBar.visibility = View.GONE
        loadingSpinner.visibility = View.GONE
        renderState()
    }

    private fun verifyAndInitialize() {
        if (!modelFile.isFile) {
            screenMessage = getString(R.string.model_status_not_downloaded)
            renderState()
            return
        }
        screenMessage = getString(R.string.model_status_initializing)
        loadingSpinner.visibility = View.VISIBLE
        progressBar.visibility = View.GONE
        progressText.text = "Проверка размера и SHA-256, затем запуск LiteRT-LM…"
        renderState()
        GemmaProvider.initialize(this, modelFile) { ok, error ->
            screenMessage = if (ok) getString(R.string.model_ready_toast) else error
            loadingSpinner.visibility = View.GONE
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
        if (::storageText.isInitialized) {
            storageText.text = getString(R.string.model_free_space, formatBytes(availableBytes()))
        }
    }

    private fun availableBytes(): Long =
        runCatching { StatFs(modelFile.parentFile?.path ?: filesDir.path).availableBytes }.getOrDefault(0L)

    private fun formatBytes(bytes: Long): String =
        String.format(java.util.Locale.US, "%.2f ГБ", bytes / 1_000_000_000.0)

    private fun addButton(parent: LinearLayout, label: String, action: () -> Unit) {
        parent.addView(Button(this).apply {
            text = label
            setOnClickListener { action() }
        }, spaced())
    }

    private fun matchWidth() = LinearLayout.LayoutParams(-1, -2)
    private fun spaced() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        polling = false
        handler.removeCallbacks(pollRunnable)
        heroAnimator?.cancel()
        heroAnimator = null
        super.onDestroy()
    }

    companion object {
        private const val PREFERENCES = "gemma_model_download"
        private const val KEY_DOWNLOAD_ID = "download_id"
        private const val BACKGROUND = 0xFF071839.toInt()
        private const val CARD = 0xFF0E274E.toInt()
        private const val TEAL = 0xFF36DCDC.toInt()
        private const val TEXT_LIGHT = 0xFFD5E2F6.toInt()
    }
}