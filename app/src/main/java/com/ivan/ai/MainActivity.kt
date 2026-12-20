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
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.68f).toInt()
            )
        }

        val intro = sections.firstOrNull()?.first.orEmpty()
        if (intro.isNotBlank()) {
            content.addView(TextView(this).apply {
                text = intro
                textSize = 14f
                setTextColor(androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.white))
                setLineSpacing(dp(3).toFloat(), 1f)
                setPadding(dp(4), dp(4), dp(4), dp(12))
                setTextIsSelectable(true)
            })
        }

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
        }
        val bodies = mutableListOf<TextView>()
        val headers = mutableListOf<TextView>()

        fun setExpanded(expanded: Boolean) {
            bodies.forEachIndexed { index, body ->
                body.visibility = if (expanded) android.view.View.VISIBLE else android.view.View.GONE
                headers[index].text = (if (expanded) "▼  " else "＋  ") + headers[index].tag.toString()
            }
        }

        val expandAll = TextView(this).apply {
            text = getString(R.string.guide_expand_all)
            textSize = 13f
            setTextColor(androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.teal_300))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isClickable = true
            setOnClickListener { setExpanded(true) }
        }
        val collapseAll = TextView(this).apply {
            text = getString(R.string.guide_collapse_all)
            textSize = 13f
            setTextColor(androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.teal_300))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isClickable = true
            setOnClickListener { setExpanded(false) }
        }
        controls.addView(expandAll)
        controls.addView(collapseAll)
        content.addView(controls)

        sections.drop(1).forEachIndexed { index, section ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_main_info)
                setPadding(dp(12), dp(4), dp(12), dp(8))
                val params = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                params.bottomMargin = dp(8)
                layoutParams = params
            }
            val header = TextView(this).apply {
                tag = section.first
                text = "＋  ${section.first}"
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.white))
                setPadding(dp(4), dp(12), dp(4), dp(12))
                isClickable = true
                isFocusable = true
            }
            val body = TextView(this).apply {
                text = section.second
                textSize = 13.5f
                setTextColor(androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.main_text_muted))
                setLineSpacing(dp(3).toFloat(), 1f)
                setPadding(dp(4), 0, dp(4), dp(10))
                setTextIsSelectable(true)
                visibility = android.view.View.GONE
            }
            header.setOnClickListener {
                val expanded = body.visibility != android.view.View.VISIBLE
                body.visibility = if (expanded) android.view.View.VISIBLE else android.view.View.GONE
                header.text = (if (expanded) "▼  " else "＋  ") + section.first
            }
            headers.add(header)
            bodies.add(body)
            card.addView(header)
            card.addView(body)
            content.addView(card)
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.user_guide_title)
            .setView(scrollView)
            .setPositiveButton(android.R.string.ok, null)
            .show()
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
