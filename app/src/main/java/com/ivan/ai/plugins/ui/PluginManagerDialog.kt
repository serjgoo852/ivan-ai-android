package com.ivan.ai.plugins.ui

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.Toast
import com.ivan.ai.AppLanguage
import com.ivan.ai.R
import com.ivan.ai.plugins.builtin.SchemaPngPlugin
import com.ivan.ai.plugins.catalog.DownloadedSchemaPngPlugin
import com.ivan.ai.plugins.catalog.InstalledPluginStore
import com.ivan.ai.plugins.catalog.PluginCatalogClient
import com.ivan.ai.plugins.catalog.PluginCatalogEntry
import com.ivan.ai.plugins.catalog.PluginPackage
import com.ivan.ai.plugins.catalog.PluginInstallPayload
import com.ivan.ai.plugins.core.PluginPreferences
import com.ivan.ai.plugins.core.PluginRegistry
import com.ivan.ai.plugins.core.PluginToolDispatcher
import com.ivan.ai.plugins.radio.RadioPlugin
import com.ivan.ai.plugins.radio.RadioPluginBridge
import com.ivan.ai.plugins.radio.RadioPlaybackState
import com.ivan.ai.plugins.notes.NotesPackage
import com.ivan.ai.plugins.notes.NotesStore
import com.ivan.ai.plugins.ui.NotesScreenController
import com.ivan.ai.plugins.ui.StudyAssistantActivity
import com.ivan.ai.plugins.timers.TimerEngine
import com.ivan.ai.plugins.timers.TimerCommand
import com.ivan.ai.plugins.timers.TimerStateFlow
import com.ivan.ai.plugins.toys.ToyGameRuntime
import java.util.concurrent.Executors

class PluginManagerDialog(
    private val activity: Activity,
    private val onPngReady: (ByteArray) -> Unit,
    private val onInstallRadioPlugin: () -> Unit = {},
    private val onImportPluginPackage: (((PluginInstallPayload) -> Unit) -> Unit) = {},
    private val onImportRadioStations: (((Result<Int>) -> Unit) -> Unit) = {},
    private val onImportNotesPackage: (((NotesPackage) -> Unit) -> Unit) = {},
    private val onExportNotesPackage: (String) -> Unit = {}
) {
    private val preferences = PluginPreferences(activity)
    private val installedStore = InstalledPluginStore(activity)
    private val notesStore = NotesStore(activity)
    private val registry = PluginRegistry().apply {
        // Schema PNG is the protected core tool; Radio is registered while installed.
        register(SchemaPngPlugin())
        if (installedStore.isInstalled(RadioPlugin.PLUGIN_ID)) register(RadioPlugin())
        installedStore.schemaPngPackages().forEach { register(DownloadedSchemaPngPlugin(it)) }
    }
    private val dispatcher = PluginToolDispatcher(registry, preferences)
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var dialog: AlertDialog? = null
    private lateinit var list: LinearLayout
    private lateinit var countLabel: TextView

    private fun isEnglish(): Boolean = AppLanguage.current(activity) == "en"
    private fun localizedString(resId: Int): String =
        AppLanguage.wrap(activity).getString(resId)


    private fun localizedPackTitle(pack: PluginPackage): String =
        if (!isEnglish()) pack.title else pack.titleEn.ifBlank {
            when (pack.id) {
                RadioPlugin.PLUGIN_ID -> localizedString(R.string.plugin_radio_name)
                "ivan.plugin.timers" -> localizedString(R.string.plugin_timers_name)
                PluginPackage.CONVERTER_PLUGIN_ID -> localizedString(R.string.plugin_converters_name)
                PluginPackage.TOYS_PLUGIN_ID -> localizedString(R.string.plugin_toys_name)
                "diagram.process-flow" -> localizedString(R.string.plugin_process_flow_name)
                else -> pack.title
            }
        }

    private fun localizedPackDescription(pack: PluginPackage): String =
        if (!isEnglish()) pack.description else pack.descriptionEn.ifBlank {
            when (pack.id) {
                RadioPlugin.PLUGIN_ID -> localizedString(R.string.plugin_properties_radio)
                "ivan.plugin.timers" -> localizedString(R.string.plugin_properties_timers)
                PluginPackage.CONVERTER_PLUGIN_ID -> localizedString(R.string.plugin_properties_converters)
                PluginPackage.TOYS_PLUGIN_ID -> localizedString(R.string.plugin_properties_toys)
                "diagram.process-flow" -> localizedString(R.string.plugin_properties_process_flow)
                else -> pack.description
            }
        }

    private fun localizedCatalogTitle(id: String, fallback: String): String = when (id) {
        RadioPlugin.PLUGIN_ID -> localizedString(R.string.plugin_radio_name)
        "ivan.plugin.timers" -> localizedString(R.string.plugin_timers_name)
        PluginPackage.CONVERTER_PLUGIN_ID -> localizedString(R.string.plugin_converters_name)
        PluginPackage.TOYS_PLUGIN_ID -> localizedString(R.string.plugin_toys_name)
        "diagram.process-flow" -> localizedString(R.string.plugin_process_flow_name)
        else -> fallback
    }

    private fun localizedCatalogDescription(id: String, fallback: String): String = when (id) {
        RadioPlugin.PLUGIN_ID -> localizedString(R.string.plugin_properties_radio)
        "ivan.plugin.timers" -> localizedString(R.string.plugin_properties_timers)
        PluginPackage.CONVERTER_PLUGIN_ID -> localizedString(R.string.plugin_properties_converters)
        PluginPackage.TOYS_PLUGIN_ID -> localizedString(R.string.plugin_properties_toys)
        "diagram.process-flow" -> localizedString(R.string.plugin_properties_process_flow)
        else -> fallback
    }

    private fun localizedPluginTitle(id: String, fallback: String): String = when (id) {
        NotesPackage.PLUGIN_ID -> installedStore.notesPackage()?.plugin?.let { metadata ->
            if (isEnglish()) metadata.nameEn.ifBlank { metadata.name } else metadata.name
        } ?: activity.getString(R.string.plugin_notes_name)
        RadioPlugin.PLUGIN_ID -> installedStore.radioPackage()?.let(::localizedPackTitle)
            ?: activity.getString(R.string.plugin_radio_name)
        "ivan.plugin.timers" -> installedStore.timerPackage()?.let(::localizedPackTitle) ?: localizedString(R.string.plugin_timers_name)
        PluginPackage.CONVERTER_PLUGIN_ID -> installedStore.convertersPackage()?.let(::localizedPackTitle) ?: localizedString(R.string.plugin_converters_name)
        PluginPackage.TOYS_PLUGIN_ID -> installedStore.toysPackage()?.let(::localizedPackTitle) ?: activity.getString(R.string.plugin_toys_name)
        SchemaPngPlugin.PLUGIN_ID -> activity.getString(R.string.plugin_png_name)
        else -> installedStore.findById(id)?.let(::localizedPackTitle) ?: fallback
    }

    fun show() {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFFF3F7FA.toInt(), 0xFFE7F0F5.toInt(), 0xFFF8FAFC.toInt())
            )
        }
        root.addView(TextView(activity).apply {
            text = activity.getString(R.string.plugins_screen_intro)
            textSize = 13f
            setTextColor(0xFF40566A.toInt())
            setPadding(0, 0, 0, dp(8))
        })
        countLabel = TextView(activity).apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF176B50.toInt())
            setPadding(0, 0, 0, dp(10))
        }
        root.addView(countLabel)
        list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(Button(activity).apply {
            text = activity.getString(R.string.plugins_install_from_phone)
            isAllCaps = false
            minHeight = dp(54)
            textSize = 14f
            background = pluginButtonBackground(true)
            setTextColor(0xFFFFFFFF.toInt())
            setOnClickListener {
                onImportPluginPackage { payload ->
                    runCatching { installPayload(payload) }
                        .onSuccess { title ->
                            renderCards()
                            Toast.makeText(activity, activity.getString(R.string.plugins_import_success, title), Toast.LENGTH_LONG).show()
                        }
                        .onFailure { error ->
                            Toast.makeText(activity, activity.getString(R.string.plugins_import_error, error.message ?: error.javaClass.simpleName), Toast.LENGTH_LONG).show()
                        }
                }
            }
        }, LinearLayout.LayoutParams(-1, dp(54)).apply { bottomMargin = dp(10) })
        root.addView(list)
        val scroll = ScrollView(activity).apply { addView(root, ViewGroup.LayoutParams(-1, -2)) }
        dialog = AlertDialog.Builder(activity).setTitle(R.string.plugins_screen_title).setView(scroll)
            .setPositiveButton(localizedString(R.string.plugins_close), null).create()
        renderCards()
        dialog?.show()
    }

    private fun renderCards() {
        list.removeAllViews()
        registry.all().forEach { registered ->
            val descriptor = registered.descriptor
            val enabled = preferences.isEnabled(descriptor)
            val downloaded = registered as? DownloadedSchemaPngPlugin
            val radio = registered as? RadioPlugin
            val manifestDescription = when (descriptor.id) {
                SchemaPngPlugin.PLUGIN_ID -> localizedString(R.string.plugin_properties_png)
                NotesPackage.PLUGIN_ID -> localizedString(R.string.plugin_properties_notes)
                RadioPlugin.PLUGIN_ID -> installedStore.radioPackage()?.let(::localizedPackDescription)
                    ?: localizedString(R.string.plugin_properties_radio)
                "ivan.plugin.timers" -> installedStore.timerPackage()?.let(::localizedPackDescription)
                    ?: localizedString(R.string.plugin_properties_timers)
                PluginPackage.CONVERTER_PLUGIN_ID -> installedStore.convertersPackage()?.let(::localizedPackDescription)
                    ?: localizedString(R.string.plugin_properties_converters)
                PluginPackage.TOYS_PLUGIN_ID -> localizedString(R.string.plugin_properties_toys)
                "diagram.process-flow" -> localizedString(R.string.plugin_properties_process_flow)
                else -> if (downloaded != null) localizedPackDescription(downloaded.pack) else descriptor.description
            }
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = pluginCardBackground()
            }
            card.addView(TextView(activity).apply {
                text = localizedPluginTitle(descriptor.id, downloaded?.let { localizedPackTitle(it.pack) } ?: descriptor.title)
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFF17243A.toInt())
            })
            card.addView(TextView(activity).apply {
                text = activity.getString(if (enabled) R.string.plugins_status_ready else R.string.plugins_status_disabled)
                textSize = 12f
                setTextColor(if (enabled) 0xFF176B50.toInt() else 0xFF536579.toInt())
            })
            card.addView(TextView(activity).apply {
                text = activity.getString(
                    R.string.plugin_installed_version,
                    installedStore.installedVersion(descriptor.id) ?: descriptor.version
                )
                textSize = 12f
                setTextColor(0xFF536579.toInt())
                setPadding(0, dp(3), 0, dp(6))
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
                setOnClickListener {
                    val nextEnabled = !enabled
                    if (radio != null && !nextEnabled) {
                        runCatching {
                            RadioPluginBridge.send(activity.applicationContext, RadioPluginBridge.ACTION_STOP)
                        }
                    }
                    preferences.setEnabled(descriptor.id, nextEnabled)
                    renderCards()
                }
            }, LinearLayout.LayoutParams(0, dp(64), 1f))
            actions.addView(Button(activity).apply {
                text = activity.getString(if (radio != null) R.string.plugin_radio_open else R.string.plugins_run)
                isAllCaps = false
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(4), dp(4), dp(4))
                minHeight = dp(60)
                maxLines = 2
                isEnabled = enabled
                setOnClickListener {
                    if (radio != null) { RadioDialog(activity, onImportRadioStations).show(); return@setOnClickListener }
                    val pack = downloaded?.pack
                    SchemaPngDialog(
                        activity,
                        dispatcher,
                        onPngReady,
                        initialTitle = pack?.templateTitle.orEmpty(),
                        initialNodes = pack?.templateNodes?.joinToString("\n")
                            ?: activity.getString(R.string.plugin_png_default_template_nodes),
                        pluginId = descriptor.id,
                        toolId = if (downloaded == null) SchemaPngPlugin.TOOL_RENDER else DownloadedSchemaPngPlugin.TOOL_RENDER
                    ).show()
                }
            }, LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginStart = dp(8) })
            actions.addView(Button(activity).apply {
                text = localizedString(R.string.plugin_properties)
                isAllCaps = false
                textSize = 13f
                minHeight = dp(60)
                setOnClickListener { showPluginProperties(localizedPluginTitle(descriptor.id, descriptor.title), manifestDescription) }
            }, LinearLayout.LayoutParams(0, dp(64), 0.9f).apply { marginStart = dp(8) })
            card.addView(actions)
            if (radio != null) {
                card.addView(TextView(activity).apply {
                    text = activity.getString(R.string.plugin_radio_embedded_notice)
                    textSize = 12f
                    setTextColor(0xFF40566A.toInt())
                    setPadding(0, dp(8), 0, dp(4))
                })
            }
            if (downloaded != null || radio != null) {
                card.addView(Button(activity).apply {
                    text = activity.getString(R.string.plugins_uninstall)
                    isAllCaps = false
                    minHeight = dp(48)
                    setOnClickListener {
                        AlertDialog.Builder(activity)
                            .setTitle(R.string.plugins_uninstall_title)
                            .setMessage(
                                activity.getString(R.string.plugins_uninstall_confirm, localizedPluginTitle(descriptor.id, descriptor.title))
                            )
                            .setNegativeButton(R.string.plugins_cancel, null)
                            .setPositiveButton(R.string.plugins_uninstall) { _, _ ->
                                if (descriptor.id == RadioPlugin.PLUGIN_ID) {
                                    runCatching {
                                        RadioPluginBridge.send(activity.applicationContext, RadioPluginBridge.ACTION_STOP)
                                    }
                                }
                                if (installedStore.uninstall(descriptor.id)) {
                                    if (descriptor.id == RadioPlugin.PLUGIN_ID) RadioPlaybackState.setInstalled(false)
                                    if (descriptor.id == NotesPackage.PLUGIN_ID) notesStore.markPluginUninstalled()
                                    registry.remove(descriptor.id)
                                    preferences.setEnabled(descriptor.id, false)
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
        renderNotesCard()
        renderTimerCard()
        renderConverterCard()
        renderToysCard()
        renderStudyAssistantCard()
        if (::countLabel.isInitialized) {
            val count = registry.all().size + (if (installedStore.notesPackage() != null) 1 else 0) + listOfNotNull(
                installedStore.timerPackage(), installedStore.convertersPackage(),
                installedStore.toysPackage(), installedStore.studyAssistantPackage()
            ).size
            countLabel.text = AppLanguage.wrap(activity).getString(R.string.plugins_loaded_count, count)
        }
        if (::list.isInitialized) applyIvanPluginTheme(list)
    }


    private fun renderNotesCard() {
        val pluginId = NotesPackage.PLUGIN_ID
        val metadata = installedStore.notesPackage()?.plugin ?: return
        val enabled = preferences.isEnabled(pluginId, true)
        val title = localizedPluginTitle(pluginId, activity.getString(R.string.plugin_notes_name))
        val version = metadata.version.ifBlank { installedStore.installedVersion(pluginId) ?: "1.0.0" }

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = pluginCardBackground()
        }
        card.addView(TextView(activity).apply {
            text = title
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF17243A.toInt())
        })
        card.addView(TextView(activity).apply {
            text = activity.getString(
                if (enabled) R.string.plugin_notes_status_enabled else R.string.plugin_notes_status_disabled,
                notesStore.all().size
            )
            textSize = 12f
            setTextColor(if (enabled) 0xFF176B50.toInt() else 0xFF536579.toInt())
        })
        card.addView(TextView(activity).apply {
            text = activity.getString(R.string.plugin_notes_description)
            textSize = 13f
            setTextColor(0xFF526174.toInt())
            setPadding(0, dp(4), 0, dp(4))
        })
        card.addView(TextView(activity).apply {
            text = activity.getString(R.string.plugin_installed_version, version)
            textSize = 12f
            setTextColor(0xFF536579.toInt())
            setPadding(0, dp(3), 0, dp(6))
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
            setOnClickListener {
                preferences.setEnabled(pluginId, !enabled)
                renderCards()
            }
        }, LinearLayout.LayoutParams(0, dp(64), 1f))
        actions.addView(Button(activity).apply {
            text = if (isEnglish()) "Open notes" else "Открыть заметки"
            isAllCaps = false
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            minHeight = dp(60)
            maxLines = 2
            isEnabled = enabled
            setOnClickListener {
                dialog?.dismiss()
                runCatching { NotesScreenController.open(activity) }
                    .onFailure {
                        Toast.makeText(
                            activity,
                            it.message ?: "Не удалось открыть заметки.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
        }, LinearLayout.LayoutParams(0, dp(64), 1f).apply { marginStart = dp(8) })
        actions.addView(Button(activity).apply {
            text = localizedString(R.string.plugin_properties)
            isAllCaps = false
            textSize = 13f
            minHeight = dp(60)
            setOnClickListener {
                showPluginProperties(title, localizedString(R.string.plugin_properties_notes))
            }
        }, LinearLayout.LayoutParams(0, dp(64), 0.9f).apply { marginStart = dp(8) })
        card.addView(actions)

        val transferActions = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        transferActions.addView(Button(activity).apply {
            text = activity.getString(R.string.plugin_notes_import_json)
            isAllCaps = false
            textSize = 13f
            minHeight = dp(48)
            background = pluginButtonBackground()
            setTextColor(0xFF17243A.toInt())
            setOnClickListener {
                onImportNotesPackage { pack ->
                    runCatching {
                        require(pack.plugin.id == NotesPackage.PLUGIN_ID) {
                            activity.getString(R.string.plugin_error_notes_package_id)
                        }
                        val imported = notesStore.importPackage(pack)
                        notesStore.all()
                        preferences.setEnabled(pluginId, true)
                        imported
                    }.onSuccess { imported ->
                        renderCards()
                        Toast.makeText(
                            activity,
                            activity.getString(R.string.plugin_notes_imported, imported),
                            Toast.LENGTH_LONG
                        ).show()
                    }.onFailure { error ->
                        Toast.makeText(
                            activity,
                            activity.getString(R.string.plugin_notes_import_failed, error.message ?: error.javaClass.simpleName),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }, LinearLayout.LayoutParams(0, dp(50), 1f))
        transferActions.addView(Button(activity).apply {
            text = activity.getString(R.string.plugin_notes_export_json)
            isAllCaps = false
            textSize = 13f
            minHeight = dp(48)
            background = pluginButtonBackground()
            setTextColor(0xFF17243A.toInt())
            setOnClickListener {
                runCatching { notesStore.exportPackage() }
                    .onSuccess(onExportNotesPackage)
                    .onFailure { error ->
                        Toast.makeText(
                            activity,
                            activity.getString(R.string.plugin_notes_export_failed) + " " +
                                (error.message ?: error.javaClass.simpleName),
                            Toast.LENGTH_LONG
                        ).show()
                    }
            }
        }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginStart = dp(8) })
        card.addView(transferActions)

        card.addView(Button(activity).apply {
            text = activity.getString(R.string.plugins_uninstall)
            isAllCaps = false
            minHeight = dp(48)
            setOnClickListener {
                AlertDialog.Builder(activity)
                    .setTitle(R.string.plugins_uninstall_title)
                    .setMessage(activity.getString(R.string.plugins_uninstall_confirm, title))
                    .setNegativeButton(R.string.plugins_cancel, null)
                    .setPositiveButton(R.string.plugins_uninstall) { _, _ ->
                        if (installedStore.uninstall(pluginId)) {
                            // The note records remain in ivan_notes.json; only the plugin marker is removed.
                            notesStore.markPluginUninstalled()
                            preferences.setEnabled(pluginId, false)
                            renderCards()
                            Toast.makeText(activity, R.string.plugins_uninstall_success, Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(activity, R.string.plugins_uninstall_failed, Toast.LENGTH_LONG).show()
                        }
                    }
                    .show()
            }
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(6) })

        list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    private fun renderToysCard() {
        val pack = installedStore.toysPackage() ?: return
        val enabled = preferences.isEnabled(pack.id, true)
        val prefs = activity.getSharedPreferences("ivan_toys_records_v1", Activity.MODE_PRIVATE)
        val soundEnabled = prefs.getBoolean("sound_enabled", pack.toySoundEnabled)
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = pluginCardBackground()
        }
        card.addView(TextView(activity).apply {
            text = localizedPackTitle(pack); textSize = 17f
            typeface = Typeface.DEFAULT_BOLD; setTextColor(0xFF17243A.toInt())
        })
        card.addView(TextView(activity).apply {
            text = activity.getString(if (enabled) R.string.plugins_status_ready else R.string.plugins_status_disabled) +
                " · " + activity.getString(R.string.plugin_version_suffix, pack.version)
            textSize = 12f; setTextColor(if (enabled) 0xFF176B50.toInt() else 0xFF536579.toInt())
        })
        val soundRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        soundRow.addView(Button(activity).apply {
            text = activity.getString(if (soundEnabled) R.string.plugin_toys_sound_on else R.string.plugin_toys_sound_off)
            isAllCaps = false
            setOnClickListener {
                val next = !prefs.getBoolean("sound_enabled", pack.toySoundEnabled)
                prefs.edit().putBoolean("sound_enabled", next).apply()
                ToyGameRuntime.setSound(next)
                renderCards()
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        val melodyPicker = Spinner(activity)
        melodyPicker.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item,
            listOf(activity.getString(R.string.plugin_toys_melody_classic), activity.getString(R.string.plugin_toys_melody_calm), activity.getString(R.string.plugin_toys_melody_retro)))
        val selected = listOf("classic", "calm", "retro").indexOf(prefs.getString("tetris_melody", "classic").orEmpty()).coerceAtLeast(0)
        melodyPicker.setSelection(selected)
        melodyPicker.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                val melodyId = listOf("classic", "calm", "retro")[position]
                prefs.edit().putString("tetris_melody", melodyId).apply()
                ToyGameRuntime.setMelody(melodyId)
            }
        }
        soundRow.addView(melodyPicker, LinearLayout.LayoutParams(0, dp(48), 1.3f).apply { marginStart = dp(6) })
        card.addView(soundRow)
        val actions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(activity).apply {
            text = activity.getString(if (enabled) R.string.plugins_toggle_off else R.string.plugins_toggle_on)
            isAllCaps = false
            setOnClickListener {
                val next = !preferences.isEnabled(pack.id, true)
                preferences.setEnabled(pack.id, next)
                if (!next) ToyGameRuntime.close()
                renderCards()
            }
        }, LinearLayout.LayoutParams(0, dp(50), 1f))
        actions.addView(Button(activity).apply {
            text = localizedString(R.string.plugin_properties); isAllCaps = false
            setOnClickListener { showPluginProperties(localizedPackTitle(pack), localizedString(R.string.plugin_properties_toys)) }
        }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginStart = dp(6) })
        card.addView(actions)
        card.addView(Button(activity).apply {
            text = activity.getString(R.string.plugins_uninstall); isAllCaps = false
            setOnClickListener {
                AlertDialog.Builder(activity).setTitle(R.string.plugins_uninstall_title)
                    .setMessage(activity.getString(R.string.plugins_uninstall_confirm, localizedPackTitle(pack)))
                    .setNegativeButton(R.string.plugins_cancel, null)
                    .setPositiveButton(R.string.plugins_uninstall) { _, _ ->
                        ToyGameRuntime.close()
                        installedStore.uninstall(pack.id)
                        preferences.setEnabled(pack.id, false)
                        renderCards()
                    }.show()
            }
        }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(6) })
        list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    private fun renderStudyAssistantCard() {
        val pack = installedStore.studyAssistantPackage() ?: return
        val enabled = preferences.isEnabled(pack.id, true)
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = pluginCardBackground()
        }
        card.addView(TextView(activity).apply {
            text = localizedPackTitle(pack)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF17243A.toInt())
        })
        card.addView(TextView(activity).apply {
            text = if (isEnglish()) "Grades 8–9 · ${pack.studySubjects.size} subjects · ${pack.version}"
                else "8–9 классы · предметов: ${pack.studySubjects.size} · версия ${pack.version}"
            textSize = 12f
            setTextColor(if (enabled) 0xFF167A56.toInt() else 0xFF64748B.toInt())
            setPadding(0, dp(4), 0, dp(8))
        })
        val actions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(activity).apply {
            text = activity.getString(if (enabled) R.string.plugins_toggle_off else R.string.plugins_toggle_on)
            isAllCaps = false
            minHeight = dp(52)
            setOnClickListener {
                preferences.setEnabled(pack.id, !preferences.isEnabled(pack.id, true))
                renderCards()
            }
        }, LinearLayout.LayoutParams(0, dp(54), 1f))
        actions.addView(Button(activity).apply {
            text = if (isEnglish()) "Open" else "Открыть"
            isAllCaps = false
            minHeight = dp(52)
            isEnabled = enabled
            setOnClickListener {
                dialog?.dismiss()
                activity.startActivity(android.content.Intent(activity, StudyAssistantActivity::class.java))
            }
        }, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginStart = dp(8) })
        card.addView(actions)
        card.addView(Button(activity).apply {
            text = activity.getString(R.string.plugins_uninstall)
            isAllCaps = false
            minHeight = dp(46)
            setOnClickListener {
                AlertDialog.Builder(activity)
                    .setTitle(R.string.plugins_uninstall_title)
                    .setMessage(activity.getString(R.string.plugins_uninstall_confirm, localizedPackTitle(pack)))
                    .setNegativeButton(R.string.plugins_cancel, null)
                    .setPositiveButton(R.string.plugins_uninstall) { _, _ ->
                        installedStore.uninstall(pack.id)
                        preferences.setEnabled(pack.id, false)
                        renderCards()
                    }.show()
            }
        }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(6) })
        list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    private fun pluginCardBackground() = android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xFFFFFFFF.toInt(), 0xFFF4F8FB.toInt())
    ).apply {
        cornerRadius = dp(16).toFloat()
        setStroke(dp(1), 0xFFCAD8E2.toInt())
    }

    private fun pluginButtonBackground(primary: Boolean = false) =
        android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            if (primary) intArrayOf(0xFF168B83.toInt(), 0xFF236A83.toInt())
            else intArrayOf(0xFF28566B.toInt(), 0xFF20465C.toInt())
        ).apply {
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), 0x665EC9BD)
        }

    private fun applyIvanPluginTheme(group: android.view.ViewGroup) {
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            when (child) {
                is Button -> {
                    child.background = pluginButtonBackground(child.text.toString().contains(localizedString(R.string.plugins_catalog_install), true))
                    child.setTextColor(0xFFFFFFFF.toInt())
                    child.isAllCaps = false
                }
                is TextView -> {
                    val color = child.currentTextColor
                    if (color == 0xFF64748B.toInt()) child.setTextColor(0xFF536579.toInt())
                    else if (color == 0xFF526174.toInt() || color == 0xFF334155.toInt()) child.setTextColor(0xFF40566A.toInt())
                }
                is android.view.ViewGroup -> applyIvanPluginTheme(child)
            }
        }
    }

    private fun showPluginProperties(title: String, description: String) {
        val body = TextView(activity).apply {
            text = description.ifBlank { localizedString(R.string.plugin_properties_fallback) }
            textSize = 15f
            setTextColor(0xFF17243A.toInt())
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        val scroll = ScrollView(activity).apply {
            addView(body, ViewGroup.LayoutParams(-1, -2))
        }
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton(localizedString(R.string.plugins_close), null)
            .show()
    }

    private fun renderConverterCard() {
        val pack = installedStore.convertersPackage() ?: return
        val enabled = preferences.isEnabled(pack.id, true)
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = pluginCardBackground()
        }
        card.addView(TextView(activity).apply {
            text = localizedPackTitle(pack)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF17243A.toInt())
        })
        card.addView(TextView(activity).apply {
            text = activity.getString(
                R.string.plugin_converter_card_status,
                activity.getString(if (enabled) R.string.plugins_status_ready else R.string.plugins_status_disabled),
                pack.converterCategories.size,
                pack.version
            )
            textSize = 12f
            setTextColor(if (enabled) 0xFF167A56.toInt() else 0xFF64748B.toInt())
        })
        val actions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(activity).apply {
            text = if (enabled) activity.getString(R.string.plugins_toggle_off) else activity.getString(R.string.plugins_toggle_on)
            isAllCaps = false
            setOnClickListener { preferences.setEnabled(pack.id, !preferences.isEnabled(pack.id, true)); renderCards() }
        }, LinearLayout.LayoutParams(0, dp(52), 1f))
        actions.addView(Button(activity).apply {
            text = localizedString(R.string.plugin_properties)
            isAllCaps = false
            isEnabled = enabled
            setOnClickListener { showConverterInfo(pack) }
        }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(8) })
        card.addView(actions)
        card.addView(Button(activity).apply {
            text = activity.getString(R.string.plugins_uninstall)
            isAllCaps = false
            setOnClickListener {
                AlertDialog.Builder(activity).setTitle(R.string.plugins_uninstall_title)
                    .setMessage(R.string.plugin_converters_uninstall_confirm)
                    .setNegativeButton(R.string.plugins_cancel, null)
                    .setPositiveButton(R.string.plugins_uninstall) { _, _ ->
                        installedStore.uninstall(pack.id)
                        preferences.setEnabled(pack.id, false)
                        renderCards()
                    }.show()
            }
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(6) })
        list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    private fun localizedConverterCategoryTitle(category: com.ivan.ai.plugins.converters.ConverterCategory): String =
        if (isEnglish()) category.titleEn.ifBlank { category.title } else category.title

    private fun localizedConverterUnitTitle(unit: com.ivan.ai.plugins.converters.ConverterUnit): String =
        if (isEnglish()) unit.titleEn.ifBlank { unit.title } else unit.title

    private fun showConverterInfo(pack: PluginPackage) {
        if (!preferences.isEnabled(pack.id, true)) return
        val categoryDetails = pack.converterCategories.joinToString("\n\n") { category ->
            val units = category.units.joinToString(", ") { unit ->
                "${localizedConverterUnitTitle(unit)} (${unit.symbol})"
            }
            "${localizedConverterCategoryTitle(category)}: $units"
        }
        val description = localizedPackDescription(pack)
        val body = listOf(description, categoryDetails).filter { it.isNotBlank() }.joinToString("\n\n")
        showPluginProperties(localizedPackTitle(pack), body.ifBlank {
            localizedString(R.string.plugin_properties_converters)
        })
    }
    private fun renderTimerCard() {
        val pack = installedStore.timerPackage() ?: return
        val enabled = preferences.isEnabled(pack.id, true)
        if (enabled) TimerEngine.initialize(activity)
        val timerSnapshot = TimerStateFlow.state.value
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = pluginCardBackground()
        }
        card.addView(TextView(activity).apply {
            text = localizedPackTitle(pack)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF17243A.toInt())
        })
        card.addView(TextView(activity).apply {
            val state = if (!enabled) activity.getString(R.string.plugins_status_disabled) else if (timerSnapshot != null) {
                val left = if (timerSnapshot.isPaused) timerSnapshot.remainingMillis
                    else (timerSnapshot.endAtEpochMillis - System.currentTimeMillis()).coerceAtLeast(0L)
                val seconds = (left + 999L) / 1000L
                activity.getString(R.string.plugin_timer_active_status, timerSnapshot.label, seconds / 60L, seconds % 60L)
            } else activity.getString(R.string.plugin_timer_idle_status)
            text = "$state · " + activity.getString(R.string.plugin_version_suffix, pack.version)
            textSize = 12f
            setTextColor(if (enabled) 0xFF167A56.toInt() else 0xFF64748B.toInt())
        })

        val actions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(activity).apply {
            text = activity.getString(if (enabled) R.string.plugins_toggle_off else R.string.plugins_toggle_on)
            isAllCaps = false
            setOnClickListener {
                val nextEnabled = !preferences.isEnabled(pack.id, true)
                preferences.setEnabled(pack.id, nextEnabled)
                if (!nextEnabled) TimerEngine.stopAll()
                renderCards()
            }
        }, LinearLayout.LayoutParams(0, dp(52), 1f))
        actions.addView(Button(activity).apply {
            text = activity.getString(R.string.plugin_timer_open)
            isAllCaps = false
            isEnabled = enabled
            setOnClickListener { showTimerControls(pack) }
        }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(8) })
        actions.addView(Button(activity).apply {
            text = localizedString(R.string.plugin_properties)
            isAllCaps = false
            setOnClickListener { showPluginProperties(localizedPackTitle(pack), localizedString(R.string.plugin_properties_timers)) }
        }, LinearLayout.LayoutParams(0, dp(52), 0.9f).apply { marginStart = dp(8) })
        card.addView(actions)
        card.addView(Button(activity).apply {
            text = activity.getString(R.string.plugins_uninstall)
            isAllCaps = false
            setOnClickListener {
                AlertDialog.Builder(activity).setTitle(R.string.plugins_uninstall_title)
                    .setMessage(R.string.plugin_timers_uninstall_confirm)
                    .setNegativeButton(R.string.plugins_cancel, null)
                    .setPositiveButton(R.string.plugins_uninstall) { _, _ ->
                        TimerEngine.stopAll()
                        installedStore.uninstall(pack.id)
                        preferences.setEnabled(pack.id, false)
                        renderCards()
                    }.show()
            }
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(6) })
        list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    private fun showTimerControls(pack: PluginPackage) {
        if (!preferences.isEnabled(pack.id, true)) return
        TimerEngine.initialize(activity)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        val status = TextView(activity).apply {
            textSize = 16f
            setTextColor(0xFF17243A.toInt())
            setPadding(0, 0, 0, dp(8))
        }
        fun refreshStatus() {
            status.text = TimerEngine.execute(TimerCommand.Status)
        }
        refreshStatus()
        content.addView(status)
        if (pack.timerPresets.isEmpty()) {
            content.addView(TextView(activity).apply {
                text = activity.getString(R.string.plugin_timer_chat_hint)
                textSize = 13f
                setTextColor(0xFF526174.toInt())
            })
        } else {
            pack.timerPresets.forEach { preset ->
                content.addView(Button(activity).apply {
                    text = activity.getString(R.string.plugin_timer_start_preset, if (isEnglish()) preset.titleEn.ifBlank { preset.title } else preset.title)
                    isAllCaps = false
                    setOnClickListener {
                        val presetTitle = if (isEnglish()) preset.titleEn.ifBlank { preset.title } else preset.title
                        val result = TimerEngine.execute(
                            TimerCommand.Start(preset.durationSeconds * 1000L, presetTitle)
                        )
                        refreshStatus()
                        Toast.makeText(activity, result, Toast.LENGTH_SHORT).show()
                    }
                }, LinearLayout.LayoutParams(-1, dp(48)))
            }
        }
        val controls = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(Button(activity).apply {
            text = activity.getString(R.string.plugin_timer_pause_resume)
            isAllCaps = false
            setOnClickListener {
                val command = if (TimerStateFlow.state.value?.isPaused == true) {
                    TimerCommand.Resume()
                } else TimerCommand.Pause()
                Toast.makeText(activity, TimerEngine.execute(command), Toast.LENGTH_SHORT).show()
                refreshStatus()
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(Button(activity).apply {
            text = activity.getString(R.string.plugin_timer_stop)
            isAllCaps = false
            setOnClickListener {
                TimerEngine.stopAll()
                refreshStatus()
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
        content.addView(controls)
        AlertDialog.Builder(activity)
            .setTitle(localizedPackTitle(pack))
            .setView(content)
            .setPositiveButton(R.string.plugins_close, null)
            .show()
    }
    private fun installPayload(payload: PluginInstallPayload): String {
        when (payload) {
            is PluginInstallPayload.Data -> {
                val pack = payload.pack
                val previous = installedStore.installedVersion(pack.id)
                require(previous == null || compareVersions(pack.version, previous) >= 0) {
                    activity.getString(R.string.plugin_error_older_version)
                }
                when (pack.engine) {
                    PluginPackage.ENGINE_SCHEMA_PNG -> {
                        require(pack.id != RadioPlugin.PLUGIN_ID && pack.id != NotesPackage.PLUGIN_ID) {
                            activity.getString(R.string.plugin_error_reserved_id)
                        }
                        val existing = registry.find(pack.id)
                        require(existing == null || existing is DownloadedSchemaPngPlugin) {
                            activity.getString(R.string.plugin_error_duplicate_id)
                        }
                        installedStore.install(pack)
                        registry.replace(DownloadedSchemaPngPlugin(pack))
                        preferences.setEnabled(pack.id, true)
                    }
                    PluginPackage.ENGINE_CONVERTERS -> {
                        require(pack.id == PluginPackage.CONVERTER_PLUGIN_ID) { activity.getString(R.string.plugin_error_converters_id) }
                        installedStore.install(pack)
                        preferences.setEnabled(pack.id, true)
                    }
                    PluginPackage.ENGINE_TIMERS -> {
                        require(pack.id == "ivan.plugin.timers") { activity.getString(R.string.plugin_error_timers_id) }
                        installedStore.install(pack)
                        preferences.setEnabled(pack.id, true)
                    }
                    PluginPackage.ENGINE_TOYS -> {
                        require(pack.id == PluginPackage.TOYS_PLUGIN_ID) { localizedString(R.string.plugin_error_toys_id) }
                        installedStore.install(pack)
                        preferences.setEnabled(pack.id, true)
                    }
                    PluginPackage.ENGINE_RADIO -> {
                        require(pack.id == RadioPlugin.PLUGIN_ID) { activity.getString(R.string.plugin_error_radio_id) }
                        installedStore.install(pack)
                        registry.replace(RadioPlugin())
                        RadioPlaybackState.setInstalled(true)
                        preferences.setEnabled(pack.id, true)
                    }
                    PluginPackage.ENGINE_STUDY_ASSISTANT -> {
                        require(pack.id == PluginPackage.STUDY_ASSISTANT_PLUGIN_ID) {
                            "Неверный ID учебного помощника."
                        }
                        installedStore.install(pack)
                        preferences.setEnabled(pack.id, true)
                    }
                    else -> error(activity.getString(R.string.plugin_error_unsupported_type))
                }
                return pack.title
            }
            is PluginInstallPayload.Notes -> {
                val pack = payload.pack
                require(pack.plugin.id == NotesPackage.PLUGIN_ID) { activity.getString(R.string.plugin_error_notes_id) }
                val previous = installedStore.installedVersion(pack.plugin.id)
                require(previous == null || compareVersions(pack.plugin.version, previous) >= 0) {
                    activity.getString(R.string.plugin_error_older_notes_version)
                }
                notesStore.importPackage(pack)
                installedStore.installNotes(pack)
                notesStore.all()
                preferences.setEnabled(NotesPackage.PLUGIN_ID, true)
                return pack.plugin.name
            }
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
                background = pluginCardBackground()
            }
            card.addView(TextView(activity).apply {
                text = if (isEnglish()) entry.titleEn.ifBlank { localizedCatalogTitle(entry.id, entry.title) } else entry.title
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFF17243A.toInt())
            })
            card.addView(TextView(activity).apply {
                text = if (isEnglish()) entry.descriptionEn.ifBlank { localizedCatalogDescription(entry.id, entry.description) } else entry.description
                textSize = 13f
                setTextColor(0xFF526174.toInt())
                setPadding(0, dp(4), 0, dp(8))
            })
            card.addView(Button(activity).apply {
                text = activity.getString(if (installed) R.string.plugins_catalog_check_update else R.string.plugins_catalog_install)
                isAllCaps = false
                minHeight = dp(52)
                setOnClickListener {
                    if (entry.id == NotesPackage.PLUGIN_ID) installNotesFromCatalog(entry, this)
                    else installFromCatalog(entry, this)
                }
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

    private fun installNotesFromCatalog(entry: PluginCatalogEntry, button: Button) {
        button.isEnabled = false
        button.text = activity.getString(R.string.plugins_catalog_downloading)
        io.execute {
            val result = runCatching {
                val pack = PluginCatalogClient().downloadNotes(entry)
                val previous = installedStore.notesPackage()
                if (previous != null && compareVersions(pack.plugin.version, previous.plugin.version) <= 0) {
                    null
                } else {
                    if (pack.notes.isNotEmpty()) notesStore.importPackage(pack)
                    installedStore.installNotes(pack)
                    notesStore.all()
                    preferences.setEnabled(NotesPackage.PLUGIN_ID, true)
                    pack.plugin.name to (previous != null)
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
                        renderCards()
                        button.isEnabled = true
                        button.text = activity.getString(R.string.plugins_catalog_installed)
                        Toast.makeText(
                            activity,
                            if (update.second) R.string.plugins_catalog_updated else R.string.plugins_catalog_success,
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }.onFailure {
                    button.isEnabled = true
                    button.text = activity.getString(R.string.plugins_catalog_check_update)
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.plugins_catalog_error, it.message ?: ""),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun installFromCatalog(entry: PluginCatalogEntry, button: Button) {
        button.isEnabled = false
        button.text = activity.getString(R.string.plugins_catalog_downloading)
        io.execute {
            val result = runCatching {
                val pack = PluginCatalogClient().download(entry)
                require(pack.id == entry.id) { "Catalog plugin ID mismatch." }
                val previous = installedStore.findById(pack.id)
                if (previous != null && compareVersions(pack.version, previous.version) <= 0) {
                    null
                } else {
                    when (pack.engine) {
                        PluginPackage.ENGINE_STUDY_ASSISTANT -> {
                            require(InstalledPluginStorePolicy.isStudyAssistant(pack)) {
                                "Неверный пакет учебного помощника."
                            }
                            installedStore.install(pack)
                            preferences.setEnabled(pack.id, true)
                            pack to (previous != null)
                        }
                        PluginPackage.ENGINE_SCHEMA_PNG -> {
                            require(pack.id != RadioPlugin.PLUGIN_ID && pack.id != NotesPackage.PLUGIN_ID) {
                                activity.getString(R.string.plugin_error_reserved_id)
                            }
                            val existing = registry.find(pack.id)
                            require(existing == null || existing is DownloadedSchemaPngPlugin) {
                                activity.getString(R.string.plugin_error_duplicate_id)
                            }
                            installedStore.install(pack)
                            pack to (previous != null)
                        }
                        else -> error("Этот движок нельзя устанавливать через общий обработчик каталога.")
                    }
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
                        if (pack.engine == PluginPackage.ENGINE_SCHEMA_PNG) {
                            registry.replace(DownloadedSchemaPngPlugin(pack))
                            preferences.setEnabled(pack.id, true)
                        }
                        // Study Assistant is rendered from its installed data package,
                        // not registered as a Schema-PNG tool.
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
