package com.ivan.ai.plugins.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateFormat
import android.view.Gravity
import android.view.WindowManager
import android.widget.*
import androidx.core.content.ContextCompat
import com.ivan.ai.AppLanguage
import com.ivan.ai.plugins.notes.*
import java.util.Calendar
import java.util.Date

/** Notes editor and list. All writes go through NotesStore/ivan_notes.json. */
class NotesDialog(
    private val activity: Activity,
    private val store: NotesStore,
    private val importNotes: (((NotesPackage) -> Unit) -> Unit),
    private val exportNotes: (String) -> Unit,
    private val onVoiceCommand: () -> Unit = {}
) {
    private fun t(ru: String, en: String) = if (AppLanguage.current(activity) == "en") en else ru
    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()
    private fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private fun button(label: String, action: () -> Unit) = Button(activity).apply {
        text = label
        isAllCaps = false
        setOnClickListener { action() }
    }
    private fun guarded(action: () -> Unit) {
        runCatching(action).onFailure {
            AlertDialog.Builder(activity).setTitle(t("Ошибка заметок", "Notes error"))
                .setMessage(it.message ?: it.javaClass.simpleName).setPositiveButton("OK", null).show()
        }
    }

    fun show(openNoteId: String? = null, onDismiss: (() -> Unit)? = null) {
        val root = column().apply { setPadding(dp(14), dp(10), dp(14), dp(8)) }
        lateinit var listDialog: AlertDialog
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        header.addView(TextView(activity).apply {
            text = t("Заметки", "Notes")
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF17324F.toInt())
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(button(t("🎤 Голос", "🎤 Voice")) { onVoiceCommand() }.apply {
            minHeight = dp(44)
            setPadding(dp(10), 0, dp(10), 0)
        })
        header.addView(button(t("✕ Закрыть", "✕ Close")) { listDialog.dismiss() }.apply {
            minHeight = dp(44)
            setPadding(dp(12), 0, dp(12), 0)
            setTextColor(0xFFFFFFFF.toInt())
            background = activity.getDrawable(com.ivan.ai.R.drawable.bg_notes_action)
        })
        root.addView(header)
        val search = EditText(activity).apply { hint = t("Поиск заметок", "Search notes"); isSingleLine = true }
        root.addView(search)
        val actions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(actions)
        val list = column()
        root.addView(ScrollView(activity).apply { addView(list) }, LinearLayout.LayoutParams(-1, dp(360)))

        fun refresh() {
            val query = search.text.toString().trim()
            val notes = store.loadForUi().filter {
                query.isEmpty() || it.title.contains(query, true) || it.text.contains(query, true) || it.tag.contains(query, true)
            }
            list.removeAllViews()
            if (notes.isEmpty()) list.addView(TextView(activity).apply {
                text = t("Пока нет заметок. Нажмите «Новая», чтобы создать запись.", "No notes yet. Tap New to create one.")
                setPadding(dp(8), dp(18), dp(8), dp(18))
            })
            notes.forEach { note ->
                val row = column().apply {
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    background = activity.getDrawable(com.ivan.ai.R.drawable.bg_notes_row)
                }
                row.addView(TextView(activity).apply {
                    text = (if (note.pinned) "★ " else "") + note.title
                    typeface = Typeface.DEFAULT_BOLD
                    textSize = 15f
                    setTextColor(0xFF17324F.toInt())
                    maxLines = 2
                })
                row.addView(TextView(activity).apply {
                    text = note.text
                    maxLines = 3
                    textSize = 13f
                    setTextColor(0xFF52718A.toInt())
                })
                note.reminderAt?.let { at ->
                    row.addView(TextView(activity).apply {
                        text = "◷ " + DateFormat.getDateFormat(activity).format(Date(at)) + " " +
                            DateFormat.getTimeFormat(activity).format(Date(at))
                        textSize = 12f
                        setTextColor(0xFF1769C2.toInt())
                    })
                }
                val controls = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                controls.addView(button(t("Изменить", "Edit")) {
                    edit(note) { guarded { refresh() } }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                controls.addView(button(if (note.pinned) t("Открепить", "Unpin") else t("Закрепить", "Pin")) {
                    guarded { store.update(note.id, note.text, !note.pinned); refresh() }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                controls.addView(button(t("Удалить", "Delete")) {
                    AlertDialog.Builder(activity)
                        .setMessage(t("Удалить эту заметку? Напоминание также будет отменено.", "Delete this note and cancel its reminder?"))
                        .setNegativeButton(t("Отмена", "Cancel"), null)
                        .setPositiveButton(t("Удалить", "Delete")) { _, _ ->
                            guarded { store.delete(note.id); refresh() }
                        }.show()
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(controls)
                list.addView(row)
                list.addView(android.view.View(activity), LinearLayout.LayoutParams(1, dp(8)))
            }
        }

        actions.addView(button(t("＋ Новая", "＋ New")) { edit(null) { guarded { refresh() } } },
            LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(button(t("Импорт", "Import")) {
            importNotes { pack ->
                AlertDialog.Builder(activity)
                    .setMessage(t("Объединить заметки по ID? Совпадающие записи будут обновлены.", "Merge notes by ID? Matching entries will be updated."))
                    .setNegativeButton(t("Отмена", "Cancel"), null)
                    .setPositiveButton(t("Импорт", "Import")) { _, _ -> guarded { store.importPackage(pack); refresh() } }
                    .show()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(button(t("Экспорт", "Export")) { guarded { exportNotes(store.exportPackage()) } },
            LinearLayout.LayoutParams(0, -2, 1f))

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { guarded { refresh() } }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        guarded { refresh() }
        listDialog = AlertDialog.Builder(activity).setView(root)
            .setPositiveButton(t("Закрыть", "Close"), null).create()
        listDialog.setOnDismissListener { onDismiss?.invoke() }
        listDialog.show()
        if (!openNoteId.isNullOrBlank()) {
            store.loadForUi().firstOrNull { it.id == openNoteId }?.let { note ->
                listDialog.window?.decorView?.post { edit(note) { guarded { refresh() } } }
            }
        }
    }

    private fun edit(note: NoteRecord?, done: () -> Unit) {
        var reminderAt: Long? = note?.reminderAt
        val body = column().apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }
        val text = EditText(activity).apply {
            hint = t("Текст заметки", "Note text")
            minLines = 4
            maxLines = 10
            gravity = Gravity.TOP
            setText(note?.text.orEmpty())
        }
        val pin = CheckBox(activity).apply {
            this.text = t("Закрепить заметку", "Pin note")
            isChecked = note?.pinned ?: false
        }
        val reminderLabel = TextView(activity).apply {
            textSize = 13f
            setTextColor(0xFF1769C2.toInt())
            setPadding(0, dp(4), 0, dp(4))
        }
        fun renderReminder() {
            reminderLabel.text = reminderAt?.let {
                t("Напоминание: ", "Reminder: ") +
                    DateFormat.getDateFormat(activity).format(Date(it)) + " " +
                    DateFormat.getTimeFormat(activity).format(Date(it))
            } ?: t("Напоминание не установлено", "No reminder set")
        }
        val setReminder = button(t("Установить напоминание", "Set reminder")) {
            val initial = Calendar.getInstance().apply { if (reminderAt != null) timeInMillis = reminderAt!! }
            DatePickerDialog(activity, { _, year, month, day ->
                val selected = Calendar.getInstance().apply {
                    timeInMillis = reminderAt ?: System.currentTimeMillis()
                    set(Calendar.YEAR, year); set(Calendar.MONTH, month); set(Calendar.DAY_OF_MONTH, day)
                }
                TimePickerDialog(activity, { _, hour, minute ->
                    selected.set(Calendar.HOUR_OF_DAY, hour)
                    selected.set(Calendar.MINUTE, minute)
                    selected.set(Calendar.SECOND, 0)
                    selected.set(Calendar.MILLISECOND, 0)
                    if (selected.timeInMillis <= System.currentTimeMillis()) {
                        Toast.makeText(activity, t("Выберите время в будущем.", "Choose a future time."), Toast.LENGTH_LONG).show()
                    } else {
                        reminderAt = selected.timeInMillis
                        renderReminder()
                    }
                }, initial.get(Calendar.HOUR_OF_DAY), initial.get(Calendar.MINUTE), DateFormat.is24HourFormat(activity)).show()
            }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH), initial.get(Calendar.DAY_OF_MONTH)).show()
        }
        val clearReminder = button(t("Убрать напоминание", "Remove reminder")) {
            reminderAt = null
            renderReminder()
        }
        body.addView(text)
        body.addView(pin)
        body.addView(reminderLabel)
        body.addView(setReminder)
        body.addView(clearReminder)

        lateinit var editor: AlertDialog
        val editorActions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        editorActions.addView(button(t("Отмена", "Cancel")) { editor.dismiss() }, LinearLayout.LayoutParams(0, -2, 1f))
        editorActions.addView(button(t("Сохранить", "Save")) {
            guarded {
                val saved = if (note == null) {
                    store.save(text.text.toString(), pin.isChecked, reminderAt)
                } else {
                    store.update(note.id, text.text.toString(), pin.isChecked, reminderAt)
                }
                if (saved.reminderAt != null) {
                    val mode = NotesReminderScheduler.schedule(activity, saved)
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
                    }
                    if (mode == NotesReminderScheduler.Mode.INEXACT) {
                        AlertDialog.Builder(activity)
                            .setMessage(t("Нет разрешения на точные будильники. Напоминание установлено в неточном режиме и может прийти с задержкой.", "Exact alarm access is unavailable. The reminder is scheduled in inexact mode and may arrive late."))
                            .setPositiveButton(t("Понятно", "OK"), null).show()
                    }
                }
                editor.dismiss()
                done()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(editorActions)
        val scroll = ScrollView(activity).apply { isFillViewport = true; addView(body) }
        editor = AlertDialog.Builder(activity)
            .setTitle(if (note == null) t("Новая заметка", "New note") else t("Редактирование заметки", "Edit note"))
            .setView(scroll)
            .create()
        editor.show()
        editor.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        renderReminder()
    }

    companion object { private const val REQUEST_NOTIFICATIONS = 7301 }
}
