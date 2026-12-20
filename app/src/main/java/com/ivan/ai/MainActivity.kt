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
        val intro = sections.firstOrNull()?.first.orEmpty()
        val guideSections = sections.drop(1)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        if (intro.isNotBlank()) {
            root.addView(TextView(this).apply {
                text = intro
                textSize = 14f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.white))
                setPadding(dp(4), dp(4), dp(4), dp(10))
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }

        val list = android.widget.ExpandableListView(this).apply {
            setGroupIndicator(null)
            divider = android.graphics.drawable.ColorDrawable(
                ContextCompat.getColor(this@MainActivity, R.color.main_text_muted)
            )
            dividerHeight = dp(1)
        }

        val adapter = object : android.widget.BaseExpandableListAdapter() {
            override fun getGroupCount(): Int = guideSections.size
            override fun getChildrenCount(groupPosition: Int): Int = 1
            override fun getGroup(groupPosition: Int): Any = guideSections[groupPosition].first
            override fun getChild(groupPosition: Int, childPosition: Int): Any =
                guideSections[groupPosition].second
            override fun getGroupId(groupPosition: Int): Long = groupPosition.toLong()
            override fun getChildId(groupPosition: Int, childPosition: Int): Long =
                (groupPosition * 1000L) + childPosition
            override fun hasStableIds(): Boolean = true
            override fun isChildSelectable(groupPosition: Int, childPosition: Int): Boolean = false

            override fun getGroupView(
                groupPosition: Int,
                isExpanded: Boolean,
                convertView: android.view.View?,
                parent: android.view.ViewGroup
            ): android.view.View {
                val row = (convertView as? TextView) ?: TextView(this@MainActivity)
                row.text = (if (isExpanded) "▼  " else "＋  ") + guideSections[groupPosition].first
                row.textSize = 14f
                row.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.white))
                row.gravity = android.view.Gravity.CENTER_VERTICAL
                row.setPadding(dp(14), dp(14), dp(12), dp(14))
                row.minHeight = dp(56)
                row.isFocusable = false
                row.isClickable = false
                row.setBackgroundResource(R.drawable.bg_main_info)
                return row
            }

            override fun getChildView(
                groupPosition: Int,
                childPosition: Int,
                isLastChild: Boolean,
                convertView: android.view.View?,
                parent: android.view.ViewGroup
            ): android.view.View {
                val row = (convertView as? TextView) ?: TextView(this@MainActivity)
                row.text = guideSections[groupPosition].second
                row.textSize = 14f
                row.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.main_text_muted))
                row.setLineSpacing(dp(5).toFloat(), 1.05f)
                row.setPadding(dp(18), dp(12), dp(14), dp(18))
                row.isFocusable = false
                row.isClickable = false
                row.setTextIsSelectable(true)
                row.setBackgroundResource(R.drawable.bg_main_info)
                return row
            }
        }
        list.setAdapter(adapter)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
        }

        fun guideControl(label: String, action: () -> Unit): android.widget.Button =
            android.widget.Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                minHeight = dp(48)
                setPadding(dp(6), dp(4), dp(6), dp(4))
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.white))
                setBackgroundResource(R.drawable.bg_main_button_pause)
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                ).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
                setOnClickListener { action() }
            }

        controls.addView(guideControl(getString(R.string.guide_expand_all)) {
            for (index in guideSections.indices) list.expandGroup(index)
        })
        controls.addView(guideControl(getString(R.string.guide_collapse_all)) {
            for (index in guideSections.indices) list.collapseGroup(index)
        })
        root.addView(controls, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(list, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.user_guide_title)
            .setView(root)
            .setPositiveButton(android.R.string.ok, null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.94f).toInt(),
                (resources.displayMetrics.heightPixels * 0.78f).toInt()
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
