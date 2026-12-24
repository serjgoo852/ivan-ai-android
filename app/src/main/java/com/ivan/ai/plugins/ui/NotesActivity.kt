package com.ivan.ai.plugins.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.ivan.ai.plugins.notes.NotesStore

/**
 * Standalone Notes screen. It reads the existing local store on demand and does not
 * subscribe to NotesStateFlow or modify the chat/overlay rendering path.
 */
class NotesActivity : AppCompatActivity() {
    private lateinit var notesContainer: LinearLayout
    private lateinit var store: NotesStore
    private var receiverRegistered = false

    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == NotesScreenController.ACTION_CLOSE_SCREEN && !isFinishing) {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = NotesStore(applicationContext)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "Заметки"
            textSize = 24f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(Button(this).apply {
            text = "Закрыть"
            setOnClickListener { finish() }
        })
        root.addView(header)

        val scroll = ScrollView(this)
        notesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        scroll.addView(notesContainer)
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
        renderNotes()
    }

    override fun onStart() {
        super.onStart()
        if (!receiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                closeReceiver,
                IntentFilter(NotesScreenController.ACTION_CLOSE_SCREEN),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }
        renderNotes()
    }

    override fun onStop() {
        if (receiverRegistered) {
            unregisterReceiver(closeReceiver)
            receiverRegistered = false
        }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        renderNotes()
    }

    private fun renderNotes() {
        if (!::notesContainer.isInitialized || !::store.isInitialized) return
        notesContainer.removeAllViews()
        val notes = store.all()
        if (notes.isEmpty()) {
            notesContainer.addView(TextView(this).apply {
                text = "Заметок пока нет."
                textSize = 16f
                setPadding(0, dp(12), 0, dp(12))
            })
            return
        }
        notes.forEach { note ->
            notesContainer.addView(TextView(this).apply {
                // The title is normally derived from the first line of the body.
                // Do not render that prefix twice (including truncated titles).
                val body = note.text
                val title = note.title.trim()
                text = if (title.isBlank() || body.trimStart().startsWith(title, ignoreCase = true)) {
                    body
                } else {
                    "$title\n$body"
                }
                setSingleLine(false)
                maxLines = Int.MAX_VALUE
                ellipsize = null
                textSize = 16f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setBackgroundColor(0xFFF2F4F7.toInt())
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
