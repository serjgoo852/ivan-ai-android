package com.ivan.ai.plugins.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.ivan.ai.AppLanguage
import com.ivan.ai.plugins.notes.NotesAlarmService
import com.ivan.ai.plugins.notes.NotesStore

/** Full-screen surface for a ringing Notes reminder. */
class NotesAlarmActivity : Activity() {
    private fun t(ru: String, en: String) = if (AppLanguage.current(this) == "en") en else ru
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.rgb(18, 52, 90)
        window.navigationBarColor = Color.rgb(18, 52, 90)

        val noteId = intent.getStringExtra(NotesAlarmService.EXTRA_NOTE_ID)
        val note = noteId?.let { id ->
            runCatching { NotesStore(this).loadForUi().firstOrNull { it.id == id } }.getOrNull()
        }
        if (noteId.isNullOrBlank() || note == null || note.reminderAt == null) {
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(32), dp(24), dp(32))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(18, 52, 90), Color.rgb(23, 105, 194))
            )
        }
        root.addView(TextView(this).apply {
            text = t("НАПОМИНАНИЕ", "REMINDER")
            textSize = 14f
            letterSpacing = 0.18f
            setTextColor(Color.rgb(57, 214, 193))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = note.title
            textSize = 25f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(12))
        })
        root.addView(TextView(this).apply {
            text = note.text
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            maxLines = 10
            setPadding(0, 0, 0, dp(28))
        })
        root.addView(alarmButton(t("Открыть заметку", "Open note"), Color.rgb(18, 191, 174)) {
            startActivity(Intent(this, NotesActivity::class.java)
                .putExtra(NotesActivity.EXTRA_NOTE_ID, note.id)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        }, LinearLayout.LayoutParams(-1, dp(54)).apply { bottomMargin = dp(12) })
        root.addView(alarmButton(t("Выключить", "Stop alarm"), Color.rgb(255, 255, 255)) {
            runCatching { NotesStore(this).clearReminder(note.id) }
            NotesAlarmService.stop(this, note.id)
            finish()
        }, LinearLayout.LayoutParams(-1, dp(54)))
        setContentView(root)
    }

    private fun alarmButton(label: String, color: Int, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (color == Color.WHITE) Color.rgb(18, 52, 90) else Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(color)
        }
        backgroundTintList = null
        setOnClickListener { action() }
    }
}
