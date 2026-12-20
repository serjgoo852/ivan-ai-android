package com.ivan.ai

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.ivan.ai.databinding.ActivityMainBinding
import com.ivan.ai.service.OverlayForegroundService
import com.ivan.ai.service.OverlayImportContract

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val documentPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        forwardImportedUri(uri, isActivation = false)
    }
    private val activationPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        forwardImportedUri(uri, isActivation = true)
    }

    private val requestAudioPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                binding.overlayStatus.text = getString(R.string.microphone_permission_denied)
            }
            startOverlayService()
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

        binding.btnGuide.setOnClickListener { showUserGuide() }

        binding.btnLanguageRussian.setOnClickListener { changeLanguage("ru") }
        binding.btnLanguageEnglish.setOnClickListener { changeLanguage("en") }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePickerRequest(intent)
    }

    private fun handlePickerRequest(intent: Intent?) {
        when (intent?.action) {
            OverlayImportContract.ACTION_PICK_DOCUMENT -> documentPicker.launch(arrayOf("*/*"))
            OverlayImportContract.ACTION_PICK_ACTIVATION -> activationPicker.launch(arrayOf("*/*"))
        }
    }

    private fun forwardImportedUri(uri: Uri?, isActivation: Boolean) {
        if (uri == null) return
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val importIntent = Intent(this, OverlayForegroundService::class.java).apply {
            action = OverlayImportContract.ACTION_IMPORT_URI
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(OverlayImportContract.EXTRA_IS_ACTIVATION, isActivation)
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
        val sections = parseGuideSections(getString(R.string.user_guide_content))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(14))
        }

        fun addGuideText(
            value: String,
            size: Float,
            color: Int,
            bold: Boolean = false,
            left: Int = 0,
            top: Int = 0,
            bottom: Int = 8
        ) {
            if (value.isBlank()) return
            root.addView(TextView(this).apply {
                text = value
                textSize = size
                setTextColor(ContextCompat.getColor(this@MainActivity, color))
                if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
                setLineSpacing(dp(3).toFloat(), 1.04f)
                setPadding(dp(left), dp(top), dp(4), dp(bottom))
                setTextIsSelectable(true)
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }

        val intro = sections.firstOrNull()?.first.orEmpty()
        if (intro.isNotBlank()) {
            addGuideText(intro, 14f, R.color.white, bold = true, bottom = 14)
        }

        sections.drop(1).forEachIndexed { index, section ->
            val heading = section.first.replace(Regex("^\\d+\\.\\s*"), "").trim()
            val headingRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(10), dp(12))
                setBackgroundResource(R.drawable.bg_main_info)
            }
            headingRow.addView(TextView(this).apply {
                text = (index + 1).toString()
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.white))
                gravity = android.view.Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(ContextCompat.getColor(this@MainActivity, R.color.teal_500))
                }
                layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
            })
            headingRow.addView(TextView(this).apply {
                text = heading
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.white))
                setPadding(dp(10), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            root.addView(headingRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(4)
            })

            val bodyLines = section.second.lines()
            var bulletIndex = 0
            bodyLines.forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isBlank()) return@forEach
                val isBullet = line.startsWith("•") || line.startsWith("-")
                if (isBullet) {
                    bulletIndex++
                    val text = line.removePrefix("•").removePrefix("-").trim()
                    val bulletRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.TOP
                        setPadding(dp(12), dp(5), dp(8), dp(5))
                    }
                    bulletRow.addView(TextView(this).apply {
                        this.text = "•"
                        textSize = 16f
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.white))
                        setPadding(0, 0, dp(8), 0)
                    })
                    bulletRow.addView(TextView(this).apply {
                        this.text = text
                        textSize = 14f
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.main_text_muted))
                        setLineSpacing(dp(3).toFloat(), 1.04f)
                        setTextIsSelectable(true)
                    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    root.addView(bulletRow, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ))
                } else {
                    addGuideText(line, 14f, R.color.main_text_muted, left = 12, top = 4, bottom = 5)
                }
            }
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(root, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ))
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.user_guide_title)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.94f).toInt(),
                (resources.displayMetrics.heightPixels * 0.82f).toInt()
            )
        }
        dialog.show()
    }

    private fun parseGuideSections(raw: String): List<Pair<String, String>> {
        val headings = raw.lines().mapIndexedNotNull { index, line ->
            val value = line.trim()
            if (value.matches(Regex("^\\d+\\.\\s+.+")) ||
                value.startsWith("КРАТКО:") || value.startsWith("IN SHORT:")) {
                index to value
            } else null
        }
        if (headings.isEmpty()) return listOf("" to raw)
        val lines = raw.lines()
        val result = mutableListOf<Pair<String, String>>()
        val intro = lines.subList(0, headings.first().first).joinToString("\n").trim()
        result.add(intro to "")
        headings.forEachIndexed { index, heading ->
            val bodyStart = heading.first + 1
            val bodyEnd = if (index + 1 < headings.size) headings[index + 1].first else lines.size
            val body = lines.subList(bodyStart, bodyEnd).joinToString("\n").trim()
            result.add(heading.second to body)
        }
        return result
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun changeLanguage(language: String) {
        if (AppLanguage.setLanguage(this, language)) {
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

    private fun startOverlayService() {
        ContextCompat.startForegroundService(
            this,
            Intent(this, OverlayForegroundService::class.java)
        )
    }
}
