package com.ivan.ai.plugins.ui

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.text.InputType
import com.ivan.ai.R
import com.ivan.ai.plugins.builtin.SchemaPngPlugin
import com.ivan.ai.plugins.catalog.DownloadedSchemaPngPlugin
import com.ivan.ai.plugins.catalog.InstalledPluginStore
import com.ivan.ai.plugins.catalog.PluginCatalogClient
import com.ivan.ai.plugins.catalog.PluginCatalogEntry
import com.ivan.ai.plugins.core.PluginPreferences
import com.ivan.ai.plugins.core.PluginRegistry
import com.ivan.ai.plugins.core.PluginToolDispatcher
import java.util.concurrent.Executors

class PluginManagerDialog(
    private val activity: Activity,
    private val onPngReady: (ByteArray) -> Unit,
    private val onPickPluginFile: ((Uri?) -> Unit) -> Unit
) {
    private val preferences = PluginPreferences(activity)
    private val installedStore = InstalledPluginStore(activity)
    private val registry = PluginRegistry().apply {
        register(SchemaPngPlugin())
        installedStore.all().forEach { pack ->
            when (pack.engine) {
                com.ivan.ai.plugins.catalog.PluginPackage.ENGINE_RADIO ->
                    register(com.ivan.ai.plugins.radio.RadioPlugin(pack.stations))
                com.ivan.ai.plugins.catalog.PluginPackage.ENGINE_SCHEMA_PNG,
                com.ivan.ai.plugins.catalog.PluginPackage.ENGINE_DIAGRAM_PRO ->
                    register(DownloadedSchemaPngPlugin(pack))
            }
        }
    }
    private val dispatcher = PluginToolDispatcher(registry, preferences)
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var dialog: AlertDialog? = null
    private lateinit var list: LinearLayout

    fun show() {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(4))
        }
        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.plugins_screen_intro)
            textSize = 13f
            setTextColor(0xFF64748B.toInt())
            setPadding(0, 0, 0, dp(10))
        })
        root.addView(Button(activity).apply {
            text = activity.getString(R.string.plugins_download_button)
            isAllCaps = false
            minHeight = dp(52)
            setOnClickListener { showSourceChooser() }
        }, LinearLayout.LayoutParams(-1, dp(56)).apply { bottomMargin = dp(12) })
        list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        val scroll = ScrollView(activity).apply { addView(root, ViewGroup.LayoutParams(-1, -2)) }
        dialog = AlertDialog.Builder(activity).setTitle(R.string.plugins_screen_title).setView(scroll)
            .setPositiveButton(R.string.plugins_close, null).create()
        renderCards()
        dialog?.show()
    }

    private fun renderCards() {
        list.removeAllViews()
        registry.all().forEach { registered ->
            val descriptor = registered.descriptor
            val enabled = preferences.isEnabled(descriptor)
            val downloaded = registered as? DownloadedSchemaPngPlugin
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setBackgroundColor(0xFFF0F4F8.toInt())
            }
            card.addView(TextView(activity).apply {
                text = descriptor.title
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFF17243A.toInt())
            })
            card.addView(TextView(activity).apply {
                text = descriptor.description
                textSize = 13f
                setTextColor(0xFF526174.toInt())
                setPadding(0, dp(5), 0, dp(8))
            })
            card.addView(TextView(activity).apply {
                text = activity.getString(if (enabled) R.string.plugins_status_ready else R.string.plugins_status_disabled)
                textSize = 12f
                setTextColor(if (enabled) 0xFF167A56.toInt() else 0xFF64748B.toInt())
            })
            val actions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(Button(activity).apply {
                text = activity.getString(if (enabled) R.string.plugins_toggle_off else R.string.plugins_toggle_on)
                isAllCaps = false
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(4), dp(4), dp(4))
                minHeight = dp(60)
                maxLines = 2
                setOnClickListener { preferences.setEnabled(descriptor.id, !enabled); renderCards() }
            }, LinearLayout.LayoutParams(0, dp(64), 1f))
            actions.addView(Button(activity).apply {
                visibility = if (downloaded == null) android.view.View.GONE else android.view.View.VISIBLE
                text = activity.getString(R.string.plugins_run)
                isAllCaps = false
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(4), dp(4), dp(4))
                minHeight = dp(60)
                maxLines = 2
                isEnabled = enabled
                setOnClickListener {
                    val pack = downloaded?.pack
                    SchemaPngDialog(
                        activity,
                        dispatcher,
                        onPngReady,
                        initialTitle = pack?.templateTitle.orEmpty(),
                        initialNodes = pack?.templateNodes?.joinToString("\n")
                            ?: "Пользователь\nРеестр плагинов\nДиспетчер инструментов\nPNG-конструктор",
                        pluginId = descriptor.id,
                        toolId = if (downloaded == null) SchemaPngPlugin.TOOL_RENDER else DownloadedSchemaPngPlugin.TOOL_RENDER
                    ).show()
                }
            }, LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginStart = dp(8) })
            card.addView(actions)
            if (downloaded != null || descriptor.id == "radio.internet") {
                card.addView(Button(activity).apply {
                    text = activity.getString(R.string.plugins_uninstall)
                    isAllCaps = false
                    setOnClickListener {
                        AlertDialog.Builder(activity)
                            .setTitle(R.string.plugins_uninstall_title)
                            .setMessage(activity.getString(R.string.plugins_uninstall_confirm, descriptor.title))
                            .setNegativeButton(R.string.plugins_cancel, null)
                            .setPositiveButton(R.string.plugins_uninstall) { _, _ ->
                                if (installedStore.uninstall(descriptor.id)) {
                                    registry.remove(descriptor.id)
                                    renderCards()
                                    Toast.makeText(activity, R.string.plugins_uninstall_success, Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(activity, R.string.plugins_uninstall_failed, Toast.LENGTH_LONG).show()
                                }
                            }.show()
                    }
                }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(6) })
            }
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
    }


    private fun showSourceChooser() {
        AlertDialog.Builder(activity)
            .setTitle(R.string.plugins_source_title)
            .setItems(arrayOf(
                activity.getString(R.string.plugins_source_catalog),
                activity.getString(R.string.plugins_source_file),
                activity.getString(R.string.plugins_source_url)
            )) { _, which ->
                when (which) {
                    0 -> showCatalog()
                    1 -> onPickPluginFile { uri -> if (uri != null) importFromUri(uri) }
                    2 -> showUrlDialog()
                }
            }
            .setNegativeButton(R.string.plugins_cancel, null)
            .show()
    }

    private fun importFromUri(uri: Uri) {
        Toast.makeText(activity, R.string.plugins_importing, Toast.LENGTH_SHORT).show()
        io.execute {
            val result = runCatching {
                val text = activity.contentResolver.openInputStream(uri)?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(4096)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= com.ivan.ai.plugins.catalog.PluginPackage.MAX_PACKAGE_BYTES) {
                            "Plugin JSON is too large."
                        }
                        output.write(buffer, 0, count)
                    }
                    String(output.toByteArray(), Charsets.UTF_8)
                } ?: error("Could not open selected file.")
                com.ivan.ai.plugins.catalog.PluginPackage.parse(text)
            }
            main.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                result.onSuccess { installImportedPackage(it) }
                    .onFailure { Toast.makeText(activity, activity.getString(R.string.plugins_catalog_error, it.message ?: ""), Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun showUrlDialog() {
        val input = EditText(activity).apply {
            hint = activity.getString(R.string.plugins_url_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }
        val container = LinearLayout(activity).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input, LinearLayout.LayoutParams(-1, dp(52)))
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.plugins_url_title)
            .setView(container)
            .setNegativeButton(R.string.plugins_cancel, null)
            .setPositiveButton(R.string.plugins_download_button) { _, _ ->
                val address = input.text.toString().trim()
                if (address.isBlank()) {
                    Toast.makeText(activity, R.string.plugins_url_empty, Toast.LENGTH_SHORT).show()
                } else {
                    downloadFromUrl(address)
                }
            }
            .show()
    }

    private fun downloadFromUrl(address: String) {
        Toast.makeText(activity, R.string.plugins_importing, Toast.LENGTH_SHORT).show()
        io.execute {
            val result = runCatching { PluginCatalogClient().downloadFromUrl(address) }
            main.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                result.onSuccess { installImportedPackage(it) }
                    .onFailure { Toast.makeText(activity, activity.getString(R.string.plugins_catalog_error, it.message ?: ""), Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun installImportedPackage(pack: com.ivan.ai.plugins.catalog.PluginPackage) {
        val result = runCatching {
            val previous = installedStore.all().firstOrNull { it.id == pack.id }
            if (previous != null && compareVersions(pack.version, previous.version) <= 0) {
                false
            } else {
                installedStore.install(pack)
                registerInstalledPackage(pack)
                true
            }
        }
        result.onSuccess { installed ->
            if (installed) {
                renderCards()
                Toast.makeText(activity, R.string.plugins_catalog_success, Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(activity, R.string.plugins_catalog_no_update, Toast.LENGTH_LONG).show()
            }
        }.onFailure {
            Toast.makeText(activity, activity.getString(R.string.plugins_catalog_error, it.message ?: ""), Toast.LENGTH_LONG).show()
        }
    }

    private fun showCatalog() {
        Toast.makeText(activity, R.string.plugins_catalog_loading, Toast.LENGTH_SHORT).show()
        io.execute {
            val result = runCatching { PluginCatalogClient().fetchCatalog() }
            main.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                result.onSuccess { entries -> showCatalogEntries(entries) }
                    .onFailure { Toast.makeText(activity, activity.getString(R.string.plugins_catalog_error, it.message ?: ""), Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun showCatalogEntries(entries: List<PluginCatalogEntry>) {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(4))
        }
        entries.forEach { entry ->
            val installed = installedStore.isInstalled(entry.id)
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setBackgroundColor(0xFFF0F4F8.toInt())
            }
            card.addView(TextView(activity).apply {
                text = entry.title
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFF17243A.toInt())
            })
            card.addView(TextView(activity).apply {
                text = entry.description
                textSize = 13f
                setTextColor(0xFF526174.toInt())
                setPadding(0, dp(4), 0, dp(8))
            })
            card.addView(Button(activity).apply {
                text = activity.getString(if (installed) R.string.plugins_catalog_check_update else R.string.plugins_catalog_install)
                isAllCaps = false
                minHeight = dp(52)
                setOnClickListener { installFromCatalog(entry, this) }
            })
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        val scroll = ScrollView(activity).apply { addView(content, ViewGroup.LayoutParams(-1, -2)) }
        AlertDialog.Builder(activity)
            .setTitle(R.string.plugins_catalog_title)
            .setView(scroll)
            .setPositiveButton(R.string.plugins_close, null)
            .show()
    }

    private fun installFromCatalog(entry: PluginCatalogEntry, button: Button) {
        button.isEnabled = false
        button.text = activity.getString(R.string.plugins_catalog_downloading)
        io.execute {
            val result = runCatching {
                val pack = PluginCatalogClient().download(entry)
                val previous = installedStore.all().firstOrNull { it.id == pack.id }
                if (previous != null && compareVersions(pack.version, previous.version) <= 0) {
                    null
                } else {
                    installedStore.install(pack)
                    pack to (previous != null)
                }
            }
            main.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                result.onSuccess { update ->
                    if (update == null) {
                        button.isEnabled = true
                        button.text = activity.getString(R.string.plugins_catalog_check_update)
                        Toast.makeText(activity, R.string.plugins_catalog_no_update, Toast.LENGTH_LONG).show()
                    } else {
                        val (pack, wasUpdate) = update
                        registerInstalledPackage(pack)
                        renderCards()
                        button.isEnabled = true
                        button.text = activity.getString(R.string.plugins_catalog_installed)
                        Toast.makeText(activity, if (wasUpdate) R.string.plugins_catalog_updated else R.string.plugins_catalog_success, Toast.LENGTH_LONG).show()
                    }
                }.onFailure {
                    button.isEnabled = true
                    button.text = activity.getString(R.string.plugins_catalog_check_update)
                    Toast.makeText(activity, activity.getString(R.string.plugins_catalog_error, it.message ?: ""), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun registerInstalledPackage(pack: com.ivan.ai.plugins.catalog.PluginPackage) {
        when (pack.engine) {
            com.ivan.ai.plugins.catalog.PluginPackage.ENGINE_RADIO ->
                registry.replace(com.ivan.ai.plugins.radio.RadioPlugin(pack.stations))
            com.ivan.ai.plugins.catalog.PluginPackage.ENGINE_SCHEMA_PNG,
            com.ivan.ai.plugins.catalog.PluginPackage.ENGINE_DIAGRAM_PRO ->
                registry.replace(DownloadedSchemaPngPlugin(pack))
        }
    }

    private fun compareVersions(left: String, right: String): Int {
        val a = left.split(".").map { it.toIntOrNull() ?: 0 }
        val b = right.split(".").map { it.toIntOrNull() ?: 0 }
        for (index in 0 until maxOf(a.size, b.size)) {
            val comparison = (a.getOrElse(index) { 0 }).compareTo(b.getOrElse(index) { 0 })
            if (comparison != 0) return comparison
        }
        return 0
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
}
