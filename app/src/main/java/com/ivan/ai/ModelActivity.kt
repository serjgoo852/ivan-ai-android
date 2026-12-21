package com.ivan.ai

import android.animation.ValueAnimator
import android.app.DownloadManager
import android.content.Context
import android.database.Cursor
import android.graphics.BitmapFactory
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
import android.widget.CheckBox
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
    private lateinit var primaryButton: Button
    private lateinit var progressText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var loadingSpinner: ProgressBar
    private lateinit var heroImage: ImageView
    private lateinit var consentCheckBox: CheckBox
    private var consentAccepted = false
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

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(7, 24, 57)
        window.navigationBarColor = Color.rgb(7, 24, 57)
        window.decorView.systemUiVisibility = 0
        modelFile = GemmaModelStore.modelFile(this)
        downloadManager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        consentAccepted = getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getInt(KEY_CONSENT_VERSION, 0) == CURRENT_CONSENT_VERSION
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
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(18), dp(20), dp(24))
            setBackgroundColor(BACKGROUND)
        }
        scroll.addView(content)
        setContentView(scroll)

        // The supplied 9:16 artwork has a baked-in illustrative 75% progress card.
        // Crop before that card so only DownloadManager can display real progress.
        val source = BitmapFactory.decodeResource(resources, R.drawable.ivan_loading_hero)
            ?: error(getString(R.string.model_hero_error))
        val cropHeight = (source.height * 0.67f).toInt().coerceIn(1, source.height)
        val cleanHero = android.graphics.Bitmap.createBitmap(source, 0, 0, source.width, cropHeight)
        heroImage = ImageView(this).apply {
            setImageBitmap(cleanHero)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            setMaxHeight(dp(460))
            contentDescription = getString(R.string.model_hero_description)
        }
        content.addView(heroImage, LinearLayout.LayoutParams(-1, -2))
        source.recycle()

        addExpandableDocument(content, R.string.model_guide_title, R.string.model_guide_body)
        addExpandableDocument(content, R.string.model_agreement_title, R.string.model_agreement_body)
        consentCheckBox = CheckBox(this).apply {
            text = getString(R.string.model_consent_checkbox)
            textSize = 13f
            setTextColor(Color.WHITE)
            buttonTintList = android.content.res.ColorStateList.valueOf(TEAL)
            isChecked = consentAccepted
            setOnCheckedChangeListener { _, checked ->
                consentAccepted = checked
                getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                    .putInt(KEY_CONSENT_VERSION, if (checked) CURRENT_CONSENT_VERSION else 0)
                    .apply()
                updatePrimaryButtonEnabled()
                if (!modelFile.isFile && downloadId <= 0L) {
                    statusText.text = if (checked) getString(R.string.model_status_not_downloaded)
                    else getString(R.string.model_consent_required)
                }
            }
        }
        content.addView(consentCheckBox, spaced())

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = GradientDrawable().apply {
                setColor(CARD)
                cornerRadius = dp(22).toFloat()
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
        }
        statusRow.addView(loadingSpinner, LinearLayout.LayoutParams(dp(28), dp(28)))
        statusText = TextView(this).apply {
            textSize = 16f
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
            topMargin = dp(14)
        })
        progressText = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.rgb(179, 205, 235))
            gravity = Gravity.CENTER
        }
        statusCard.addView(progressText, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(9)
        })
        content.addView(statusCard, spaced())

        primaryButton = Button(this).apply {
            text = getString(R.string.model_download_button)
            setTextColor(Color.WHITE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(17, 151, 158))
            setOnClickListener {
                when (GemmaProvider.currentSnapshot().status) {
                    GemmaProvider.Status.READY -> finish()
                    else -> if (modelFile.isFile) verifyAndInitialize() else startModelDownload()
                }
            }
        }
        content.addView(primaryButton, LinearLayout.LayoutParams(-1, dp(54)).apply {
            topMargin = dp(18)
        })

        content.addView(TextView(this).apply {
            text = getString(R.string.model_footer)
            textSize = 14f
            setTextColor(Color.rgb(179, 205, 235))
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(4))
        }, matchWidth())
    }

    private fun addExpandableDocument(parent: LinearLayout, titleRes: Int, bodyRes: Int) {
        val body = TextView(this).apply {
            text = getString(bodyRes)
            textSize = 13f
            setTextColor(Color.rgb(218, 230, 245))
            setPadding(dp(14), dp(12), dp(14), dp(14))
            setLineSpacing(dp(3).toFloat(), 1f)
            background = GradientDrawable().apply {
                setColor(CARD)
                cornerRadius = dp(14).toFloat()
            }
            visibility = View.GONE
        }
        val toggle = Button(this).apply {
            text = getString(titleRes) + "  ▾"
            isAllCaps = false
            setTextColor(Color.WHITE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(25, 62, 105))
            setOnClickListener {
                val expanded = body.visibility != View.VISIBLE
                body.visibility = if (expanded) View.VISIBLE else View.GONE
                text = getString(titleRes) + if (expanded) "  ▴" else "  ▾"
            }
        }
        parent.addView(toggle, spaced())
        parent.addView(body, spaced())
    }

    private fun updatePrimaryButtonEnabled() {
        if (!::primaryButton.isInitialized) return
        val state = GemmaProvider.currentSnapshot()
        primaryButton.isEnabled = state.status == GemmaProvider.Status.READY ||
            modelFile.isFile || consentAccepted || polling
        primaryButton.alpha = if (primaryButton.isEnabled) 1f else 0.55f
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
        if (!consentAccepted) {
            screenMessage = getString(R.string.model_consent_required)
            renderState()
            return
        }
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
            screenMessage = getString(R.string.model_directory_error)
            renderState()
            return
        }
        try {
            GemmaModelStore.invalidateHashCache(modelFile)
            if (modelFile.exists() && !modelFile.delete()) {
                error(getString(R.string.model_replace_error))
            }
            val request = DownloadManager.Request(Uri.parse(GemmaModelStore.MODEL_URL))
                .setTitle(getString(R.string.app_name))
                .setDescription(getString(R.string.model_download_notification))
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
            screenMessage = getString(R.string.model_download_started)
            polling = true
            loadingSpinner.visibility = View.GONE
            progressBar.visibility = View.VISIBLE
            progressBar.isIndeterminate = true
            handler.post(pollRunnable)
            renderState()
        } catch (error: Exception) {
            screenMessage = getString(R.string.model_download_start_error, error.message ?: getString(R.string.generic_error))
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
                        getString(R.string.model_waiting_for_network)
                    } else {
                        getString(R.string.model_download_started)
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
        progressText.text = getString(R.string.model_verification_progress)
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
        val initializing = state.status == GemmaProvider.Status.INITIALIZING ||
            screenMessage == getString(R.string.model_status_initializing)
        statusText.text = screenMessage ?: when (state.status) {
            GemmaProvider.Status.NOT_DOWNLOADED -> getString(R.string.model_status_not_downloaded)
            GemmaProvider.Status.INITIALIZING -> getString(R.string.model_status_initializing)
            GemmaProvider.Status.READY -> getString(R.string.model_status_ready)
            GemmaProvider.Status.ERROR -> getString(R.string.model_status_error, state.error ?: getString(R.string.generic_error))
        }

        // Download: real DownloadManager progress only. Verification/initialization:
        // indeterminate spinner only; never synthesize a percentage.
        loadingSpinner.visibility = if (initializing) View.VISIBLE else View.GONE
        primaryButton.visibility = if (polling || initializing) View.GONE else View.VISIBLE
        primaryButton.text = when {
            state.status == GemmaProvider.Status.READY -> getString(R.string.model_continue)
            modelFile.isFile -> getString(R.string.model_retry_verification)
            else -> getString(R.string.model_download_button)
        }
        updatePrimaryButtonEnabled()
        when {
            polling -> progressBar.visibility = View.VISIBLE
            initializing -> progressBar.visibility = View.GONE
            state.status == GemmaProvider.Status.READY -> {
                progressText.text = getString(R.string.model_ready_message)
                progressBar.visibility = View.GONE
            }
            else -> progressBar.visibility = View.GONE
        }
    }

    private fun availableBytes(): Long =
        runCatching { StatFs(modelFile.parentFile?.path ?: filesDir.path).availableBytes }.getOrDefault(0L)

    private fun formatBytes(bytes: Long): String =
        String.format(java.util.Locale.US, getString(R.string.model_gigabytes_format), bytes / 1_000_000_000.0)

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
        private const val KEY_CONSENT_VERSION = "model_consent_version"
        private const val CURRENT_CONSENT_VERSION = 1
        private const val BACKGROUND = 0xFF071839.toInt()
        private const val CARD = 0xFF0E274E.toInt()
        private const val TEAL = 0xFF36DCDC.toInt()
    }
}