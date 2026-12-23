package com.ivan.ai.plugins.ui

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.widget.*
import com.ivan.ai.AppLanguage
import com.ivan.ai.plugins.notes.*

/** Plugin-manager UI only; no overlay windows or chat touch interception. */
class NotesDialog(
    private val activity: Activity,
    private val store: NotesStore,
    private val importNotes: (((NotesPackage) -> Unit) -> Unit),
    private val exportNotes: (String) -> Unit
) {
    private fun t(ru: String, en: String) = if (AppLanguage.current(activity) == "en") en else ru
    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()
    private fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private fun button(label: String, action: () -> Unit) = Button(activity).apply {
        text = label; isAllCaps = false
        setOnClickListener { action() }
    }
    private fun guarded(action: () -> Unit) {
        runCatching(action).onFailure {
            AlertDialog.Builder(activity).setTitle(t("Ошибка заметок", "Notes error"))
                .setMessage(it.message ?: it.javaClass.simpleName).setPositiveButton("OK", null).show()
        }
    }

    fun show() {
        val root = column().apply { setPadding(dp(12), dp(8), dp(12), dp(8)) }
        val search = EditText(activity).apply { hint = t("Поиск заметок", "Search notes"); isSingleLine = true }
        root.addView(search)
        val actions = LinearLayout(activity)
        root.addView(actions)
        val list = column()
        root.addView(ScrollView(activity).apply { addView(list) }, LinearLayout.LayoutParams(-1, dp(300)))
        fun refresh() {
            val query = search.text.toString().trim()
            val notes = store.loadForUi().filter {
                query.isEmpty() || it.title.contains(query, true) || it.text.contains(query, true) || it.tag.contains(query, true)
            }
            list.removeAllViews()
            if (notes.isEmpty()) list.addView(TextView(activity).apply { text = t("Нет заметок", "No notes") })
            notes.forEach { note ->
                val row = column().apply { setPadding(dp(4), dp(6), dp(4), dp(6)) }
                row.addView(TextView(activity).apply {
                    text = (if (note.pinned) "★ " else "") + note.title
                    typeface = Typeface.DEFAULT_BOLD; maxLines = 2
                })
                row.addView(TextView(activity).apply { text = note.text; maxLines = 3 })
                val controls = LinearLayout(activity)
                controls.addView(button(t("Изменить", "Edit")) { edit(note) { guarded { refresh() } } }, LinearLayout.LayoutParams(0, -2, 1f))
                controls.addView(button(if (note.pinned) t("Открепить", "Unpin") else t("Закрепить", "Pin")) {
                    guarded { store.update(note.id, note.text, !note.pinned); refresh() }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                controls.addView(button(t("Удалить", "Delete")) {
                    AlertDialog.Builder(activity).setMessage(t("Удалить эту заметку?", "Delete this note?"))
                        .setNegativeButton(t("Отмена", "Cancel"), null)
                        .setPositiveButton(t("Удалить", "Delete")) { _, _ -> guarded { store.delete(note.id); refresh() } }.show()
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(controls); list.addView(row)
            }
        }
        actions.addView(button(t("Новая", "New")) { edit(null) { guarded { refresh() } } }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(button(t("Импорт", "Import")) {
            importNotes { pack ->
                AlertDialog.Builder(activity).setMessage(t("Объединить по ID? Совпадающие ID будут обновлены.", "Merge by ID? Matching IDs will be updated."))
                    .setNegativeButton(t("Отмена", "Cancel"), null)
                    .setPositiveButton(t("Импорт", "Import")) { _, _ -> guarded { store.importPackage(pack); refresh() } }.show()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(button(t("Экспорт", "Export")) { guarded { exportNotes(store.exportPackage()) } }, LinearLayout.LayoutParams(0, -2, 1f))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { guarded { refresh() } }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        guarded { refresh() }
        AlertDialog.Builder(activity).setTitle(t("Заметки", "Notes")).setView(root)
            .setPositiveButton(t("Закрыть", "Close"), null).show()
    }

    private fun edit(note: NoteRecord?, done: () -> Unit) {
        val body = column().apply { setPadding(dp(16), dp(8), dp(16), 0) }
        val text = EditText(activity).apply {
            hint = t("Текст заметки", "Note text"); minLines = 4; setText(note?.text.orEmpty())
            gravity = android.view.Gravity.TOP
        }
        val pin = CheckBox(activity).apply { this.text = t("Закрепить", "Pin"); isChecked = note?.pinned ?: false }
        body.addView(text); body.addView(pin)
        val dialog = AlertDialog.Builder(activity).setTitle(if (note == null) t("Новая заметка", "New note") else t("Редактирование", "Edit note"))
            .setView(body).setNegativeButton(t("Отмена", "Cancel"), null)
            .setPositiveButton(t("Сохранить", "Save"), null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                guarded {
                    if (note == null) {
                        val saved = store.save(text.text.toString())
                        if (pin.isChecked) store.update(saved.id, saved.text, true)
                    } else store.update(note.id, text.text.toString(), pin.isChecked)
                    dialog.dismiss(); done()
                }
            }
        }
        dialog.show()
    }
}
