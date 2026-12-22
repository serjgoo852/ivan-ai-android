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
import android.widget.Toast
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
import com.ivan.ai.plugins.notes.NotesPlugin
import com.ivan.ai.plugins.notes.NotesPackage
import com.ivan.ai.plugins.notes.NotesStore
import com.ivan.ai.plugins.timers.TimerEngine
import com.ivan.ai.plugins.timers.TimerCommand
import com.ivan.ai.plugins.timers.TimerStateFlow
import java.util.concurrent.Executors

class PluginManagerDialog(
    private val activity: Activity,
    private val onPngReady: (ByteArray) -> Unit,
    private val onInstallRadioPlugin: () -> Unit = {},
    private val onImportPluginPackage: (((PluginInstallPayload) -> Unit) -> Unit) = {},
    private val onImportRadioStations: ((() -> Unit) -> Unit) = {},
    private val onImportNotesPackage: (((NotesPackage) -> Unit) -> Unit) = {},
    private val onExportNotesPackage: (String) -> Unit = {}
) {
    private val preferences = PluginPreferences(activity)
    private val installedStore = InstalledPluginStore(activity)
    private val notesStore = NotesStore(activity)
    private val registry = PluginRegistry().apply {
        // Schema PNG is the protected core tool. Radio and Notes are registered only
        // while their separate data-only package is installed.
        register(SchemaPngPlugin())
        if (installedStore.isInstalled(RadioPlugin.PLUGIN_ID)) register(RadioPlugin())
        if (installedStore.isInstalled(NotesPlugin.PLUGIN_ID)) register(NotesPlugin())
        installedStore.all().forEach { register(DownloadedSchemaPngPlugin(it)) }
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
        list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        root.addView(Button(activity).apply {
            text = activity.getString(R.string.plugins_install_from_phone)
            isAllCaps = false
            minHeight = dp(54)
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
            val radio = registered as? RadioPlugin
            val notesPlugin = registered as? NotesPlugin
            val manifestDescription = when {
                notesPlugin != null -> installedStore.notesPackage()?.plugin?.description
                    ?.takeIf { it.isNotBlank() } ?: descriptor.description
                radio != null -> installedStore.radioPackage()?.description
                    ?.takeIf { it.isNotBlank() } ?: descriptor.description
                downloaded != null -> downloaded.pack.description
                else -> descriptor.description
            }
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setBackgroundColor(0xFFF0F4F8.toInt())
            }
            card.addView(TextView(activity).apply {
                text = when { radio != null -> activity.getString(R.string.plugin_radio_name); notesPlugin != null -> activity.getString(R.string.plugin_notes_name); downloaded == null -> activity.getString(R.string.plugin_png_name); else -> descriptor.title }
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFF17243A.toInt())
            })
            card.addView(TextView(activity).apply {
                text = if (notesPlugin != null) {
                    activity.getString(
                        if (enabled) R.string.plugin_notes_status_enabled else R.string.plugin_notes_status_disabled,
                        notesStore.all().size
                    )
                } else activity.getString(if (enabled) R.string.plugins_status_ready else R.string.plugins_status_disabled)
                textSize = 12f
                setTextColor(if (enabled) 0xFF167A56.toInt() else 0xFF64748B.toInt())
            })
            card.addView(TextView(activity).apply {
                text = activity.getString(
                    R.string.plugin_installed_version,
                    installedStore.installedVersion(descriptor.id) ?: descriptor.version
                )
                textSize = 12f
                setTextColor(0xFF64748B.toInt())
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
                text = activity.getString(when { notesPlugin != null -> R.string.plugin_notes_export_json; radio != null -> R.string.plugin_radio_open; else -> R.string.plugins_run })
                isAllCaps = false
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(4), dp(4), dp(4))
                minHeight = dp(60)
                maxLines = 2
                isEnabled = notesPlugin != null || enabled
                setOnClickListener {
                    if (notesPlugin != null) { onExportNotesPackage(notesStore.exportPackage()); return@setOnClickListener }
                    if (radio != null) { RadioDialog(activity, onImportRadioStations).show(); return@setOnClickListener }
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
            actions.addView(Button(activity).apply {
                text = activity.getString(R.string.plugin_properties)
                isAllCaps = false
                textSize = 13f
                minHeight = dp(60)
                setOnClickListener { showPluginProperties(descriptor.title, manifestDescription) }
            }, LinearLayout.LayoutParams(0, dp(64), 0.9f).apply { marginStart = dp(8) })
            card.addView(actions)
            if (notesPlugin != null) {
                card.addView(Button(activity).apply {
                    text = activity.getString(R.string.plugin_notes_import_json)
                    isAllCaps = false
                    minHeight = dp(48)
                    setOnClickListener {
                        onImportNotesPackage { pack ->
                            runCatching {
                                require(pack.plugin.id == NotesPackage.PLUGIN_ID) {
                                    "Неверный id JSON-пакета заметок."
                                }
                                val imported = notesStore.importPackage(pack)
                                preferences.setEnabled(NotesPlugin.PLUGIN_ID, true)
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
                }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(6) })
            }
            if (radio != null) {
                card.addView(TextView(activity).apply {
                    text = "Воспроизведение встроено в Ivan AI. Отдельный APK радио не требуется."
                    textSize = 12f
                    setTextColor(0xFF526174.toInt())
                    setPadding(0, dp(8), 0, dp(4))
                })
            }
            if (downloaded != null || radio != null || notesPlugin != null) {
                card.addView(Button(activity).apply {
                    text = activity.getString(R.string.plugins_uninstall)
                    isAllCaps = false
                    minHeight = dp(48)
                    setOnClickListener {
                        AlertDialog.Builder(activity)
                            .setTitle(R.string.plugins_uninstall_title)
                            .setMessage(
                                if (notesPlugin != null) "Удалить плагин «Заметки»? Сами записи останутся на устройстве и будут доступны после повторной установки."
                                else activity.getString(R.string.plugins_uninstall_confirm, descriptor.title)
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
                                    if (descriptor.id == NotesPlugin.PLUGIN_ID) notesStore.all()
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
        renderTimerCard()
        renderConverterCard()
    }

    private fun showPluginProperties(title: String, description: String) {
        val body = TextView(activity).apply {
            text = description.ifBlank { activity.getString(R.string.plugin_properties_fallback) }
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
            .setPositiveButton(R.string.plugins_close, null)
            .show()
    }

    private fun renderConverterCard() {
        val pack = installedStore.convertersPackage() ?: return
        val enabled = preferences.isEnabled(pack.id, true)
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(0xFFF0F4F8.toInt())
        }
        card.addView(TextView(activity).apply {
            text = pack.title
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF17243A.toInt())
        })
        card.addView(TextView(activity).apply {
            text = (if (enabled) "Включён" else "Выключен") + " · " + pack.converterCategories.size + " категорий · версия " + pack.version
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
            text = activity.getString(R.string.plugin_properties)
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
                    .setMessage("Удалить плагин «Конвертеры»?")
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

    private fun showConverterInfo(pack: PluginPackage) {
        if (!preferences.isEnabled(pack.id, true)) return
        val details = pack.converterCategories.joinToString("\n") { category ->
            "• " + category.title + ": " + category.units.take(5).joinToString(", ") { it.symbol }
        }
        AlertDialog.Builder(activity).setTitle(pack.title)
            .setMessage(pack.description + "\n\n" + details + "\n\nВ чате: «10 км в мили», «Переведи 5 кг в фунты», «32 фаренгейта в цельсий».")
            .setPositiveButton(R.string.plugins_close, null).show()
    }
    private fun renderTimerCard() {
        val pack = installedStore.timerPackage() ?: return
        val enabled = preferences.isEnabled(pack.id, true)
        if (enabled) TimerEngine.initialize(activity)
        val timerSnapshot = TimerStateFlow.state.value
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(0xFFF0F4F8.toInt())
        }
        card.addView(TextView(activity).apply {
            text = pack.title
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF17243A.toInt())
        })
        card.addView(TextView(activity).apply {
            val state = if (!enabled) "Выключен" else if (timerSnapshot != null) {
                val left = if (timerSnapshot.isPaused) timerSnapshot.remainingMillis
                    else (timerSnapshot.endAtEpochMillis - System.currentTimeMillis()).coerceAtLeast(0L)
                val seconds = (left + 999L) / 1000L
                "Включён · Активен: ${timerSnapshot.label} · %02d:%02d".format(seconds / 60L, seconds % 60L)
            } else "Включён · Нет активного таймера"
            text = "$state · версия ${pack.version}"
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
            text = "Открыть"
            isAllCaps = false
            isEnabled = enabled
            setOnClickListener { showTimerControls(pack) }
        }, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(8) })
        actions.addView(Button(activity).apply {
            text = activity.getString(R.string.plugin_properties)
            isAllCaps = false
            setOnClickListener { showPluginProperties(pack.title, pack.description) }
        }, LinearLayout.LayoutParams(0, dp(52), 0.9f).apply { marginStart = dp(8) })
        card.addView(actions)
        card.addView(Button(activity).apply {
            text = activity.getString(R.string.plugins_uninstall)
            isAllCaps = false
            setOnClickListener {
                AlertDialog.Builder(activity).setTitle(R.string.plugins_uninstall_title)
                    .setMessage("Удалить плагин «Таймеры»?")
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
                text = "В чате можно написать: «Поставь таймер на 5 минут» или «Покажи таймеры»."
                textSize = 13f
                setTextColor(0xFF526174.toInt())
            })
        } else {
            pack.timerPresets.forEach { preset ->
                content.addView(Button(activity).apply {
                    text = "Запустить: ${preset.title}"
                    isAllCaps = false
                    setOnClickListener {
                        val result = TimerEngine.execute(
                            TimerCommand.Start(preset.durationSeconds * 1000L, preset.title)
                        )
                        refreshStatus()
                        Toast.makeText(activity, result, Toast.LENGTH_SHORT).show()
                    }
                }, LinearLayout.LayoutParams(-1, dp(48)))
            }
        }
        val controls = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(Button(activity).apply {
            text = "Пауза / продолжить"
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
            text = "Стоп"
            isAllCaps = false
            setOnClickListener {
                TimerEngine.stopAll()
                refreshStatus()
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(8) })
        content.addView(controls)
        AlertDialog.Builder(activity)
            .setTitle(pack.title)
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
                    "Нельзя установить более старую версию плагина."
                }
                when (pack.engine) {
                    PluginPackage.ENGINE_SCHEMA_PNG -> {
                        require(pack.id != RadioPlugin.PLUGIN_ID && pack.id != NotesPlugin.PLUGIN_ID) {
                            "Этот ID зарезервирован для системного плагина."
                        }
                        val existing = registry.find(pack.id)
                        require(existing == null || existing is DownloadedSchemaPngPlugin) {
                            "Этот идентификатор уже занят системным плагином."
                        }
                        installedStore.install(pack)
                        registry.replace(DownloadedSchemaPngPlugin(pack))
                        preferences.setEnabled(pack.id, true)
                    }
                    PluginPackage.ENGINE_CONVERTERS -> {
                        require(pack.id == PluginPackage.CONVERTER_PLUGIN_ID) { "Неверный ID плагина конвертеров." }
                        installedStore.install(pack)
                        preferences.setEnabled(pack.id, true)
                    }
                    PluginPackage.ENGINE_TIMERS -> {
                        require(pack.id == "ivan.plugin.timers") { "Неверный ID плагина таймеров." }
                        installedStore.install(pack)
                        preferences.setEnabled(pack.id, true)
                    }
                    PluginPackage.ENGINE_RADIO -> {
                        require(pack.id == RadioPlugin.PLUGIN_ID) { "Неверный ID плагина радио." }
                        installedStore.install(pack)
                        registry.replace(RadioPlugin())
                        RadioPlaybackState.setInstalled(true)
                        preferences.setEnabled(pack.id, true)
                    }
                    else -> error("Неподдерживаемый тип плагина.")
                }
                return pack.title
            }
            is PluginInstallPayload.Notes -> {
                val pack = payload.pack
                require(pack.plugin.id == NotesPackage.PLUGIN_ID) { "Неверный ID плагина заметок." }
                val previous = installedStore.installedVersion(pack.plugin.id)
                require(previous == null || compareVersions(pack.plugin.version, previous) >= 0) {
                    "Нельзя установить более старую версию заметок."
                }
                notesStore.importPackage(pack)
                installedStore.installNotes(pack)
                notesStore.all()
                registry.replace(NotesPlugin())
                preferences.setEnabled(NotesPlugin.PLUGIN_ID, true)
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
                        registry.replace(DownloadedSchemaPngPlugin(pack))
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
