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
import android.view.Gravity
import android.view.View
import android.widget.Button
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

    private data class GuideSection(
        val title: String,
        val paragraphs: List<String>
    )

    private fun showUserGuide() {
        val rawGuide = getString(R.string.user_guide_content)
        val headingPattern = Regex("^\\\\d+\\\\.\\\\s+.+$")
        val lines = rawGuide.lines()
        val headingIndexes = lines.mapIndexedNotNull { index, line ->
            if (headingPattern.matches(line.trim())) index else null
        }
        val intro = if (headingIndexes.isNotEmpty()) {
            lines.subList(0, headingIndexes.first()).joinToString("\\n").trim()
        } else ""
        val sections = headingIndexes.mapIndexed { index, headingIndex ->
            val nextHeading = headingIndexes.getOrNull(index + 1) ?: lines.size
            val bodyEnd = (headingIndex + 1 until nextHeading).firstOrNull { lineIndex ->
                val value = lines[lineIndex].trim()
                value.startsWith("КРАТКО:") || value.startsWith("IN SHORT:")
            } ?: nextHeading
            val paragraphs = lines.subList(headingIndex + 1, bodyEnd)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .map { it.removePrefix("•").removePrefix("-").trim() }
            GuideSection(lines[headingIndex].trim(), paragraphs)
        }
        val summary = lines.lastOrNull { it.trim().startsWith("КРАТКО:") || it.trim().startsWith("IN SHORT:") }
            ?.trim().orEmpty()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }

        if (intro.isNotBlank()) {
            root.addView(TextView(this).apply {
                text = intro
                textSize = 14f
                setTextColor(android.graphics.Color.WHITE)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(dp(4), dp(4), dp(4), dp(12))
            })
        }

        val sectionControls = mutableListOf<Pair<Button, View>>()
        val sectionList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun setSectionExpanded(index: Int, expanded: Boolean) {
            val (button, body) = sectionControls[index]
            body.visibility = if (expanded) View.VISIBLE else View.GONE
            val title = sections[index].title
            button.text = "$title\\n" + getString(
                if (expanded) R.string.guide_section_hide else R.string.guide_section_read
            )
            button.background = getDrawable(
                if (expanded) R.drawable.bg_main_button_pause else R.drawable.bg_main_button_start
            )
        }

        sections.forEachIndexed { index, section ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = getDrawable(R.drawable.bg_main_info)
            }
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(dp(8), dp(4), dp(8), dp(8))
            }
            section.paragraphs.forEach { paragraph ->
                body.addView(TextView(this).apply {
                    text = "•  $paragraph"
                    textSize = 14f
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.main_text_muted))
                    setLineSpacing(dp(3).toFloat(), 1.04f)
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    setTextIsSelectable(true)
                }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ))
            }
            val button = Button(this).apply {
                text = section.title + "\\n" + getString(R.string.guide_section_read)
                textSize = 14f
                isAllCaps = false
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                setTextColor(android.graphics.Color.WHITE)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                minHeight = dp(58)
                background = getDrawable(R.drawable.bg_main_button_start)
                setOnClickListener {
                    setSectionExpanded(index, body.visibility != View.VISIBLE)
                }
            }
            card.addView(button, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            card.addView(body)
            sectionList.addView(card, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            })
            sectionControls.add(button to body)
        }

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        controls.addView(Button(this).apply {
            text = getString(R.string.guide_expand_all)
            isAllCaps = false
            setOnClickListener { sectionControls.indices.forEach { setSectionExpanded(it, true) } }
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            rightMargin = dp(5)
        })
        controls.addView(Button(this).apply {
            text = getString(R.string.guide_collapse_all)
            isAllCaps = false
            setOnClickListener { sectionControls.indices.forEach { setSectionExpanded(it, false) } }
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            leftMargin = dp(5)
        })
        root.addView(controls)

        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(sectionList, ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT
            ))
        }
        root.addView(scrollView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        if (summary.isNotBlank()) {
            root.addView(TextView(this).apply {
                text = summary
                textSize = 13f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.main_text_muted))
                setPadding(dp(4), dp(10), dp(4), dp(2))
            })
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.user_guide_title)
            .setView(root)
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
