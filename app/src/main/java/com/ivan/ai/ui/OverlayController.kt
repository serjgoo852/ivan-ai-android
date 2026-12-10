package com.ivan.ai.ui

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ivan.ai.R
import com.ivan.ai.model.ChatMessage

class OverlayController(private val context: Context) {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val inflater = LayoutInflater.from(context)
    private var handleView: View? = null
    private var panelView: View? = null
    private var panelAttached = false
    private var handleAttached = false

    fun showHandle() {
        if (handleAttached) return

        val view = inflater.inflate(R.layout.view_overlay_handle, null)
        view.setOnClickListener { togglePanel() }

        val params = WindowManager.LayoutParams(
            dp(64),
            dp(76),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = 0
            y = 0
        }

        windowManager.addView(view, params)
        handleView = view
        handleAttached = true
    }

    private fun togglePanel() {
        if (panelAttached) {
            hidePanel()
        } else {
            showPanel()
        }
    }

    private fun showPanel() {
        if (panelAttached) return

        val view = inflater.inflate(R.layout.view_overlay_panel, null)
        val recyclerView = view.findViewById<RecyclerView>(R.id.chatRecyclerView)
        val input = view.findViewById<EditText>(R.id.chatInput)
        val sendButton = view.findViewById<Button>(R.id.sendButton)
        val closeButton = view.findViewById<Button>(R.id.closeButton)
        val adapter = ChatAdapter().apply {
            addMessage(ChatMessage(context.getString(R.string.welcome_message)))
        }

        recyclerView.layoutManager = LinearLayoutManager(context)
        recyclerView.adapter = adapter

        sendButton.setOnClickListener {
            val message = input.text.toString().trim()
            if (message.isNotEmpty()) {
                adapter.addMessage(ChatMessage(message, isFromUser = true))
                adapter.addMessage(ChatMessage(context.getString(R.string.local_demo_reply)))
                recyclerView.scrollToPosition(adapter.itemCount - 1)
                input.text.clear()
            }
        }
        closeButton.setOnClickListener { hidePanel() }

        val params = WindowManager.LayoutParams(
            dp(340),
            dp(560),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = dp(8)
            y = 0
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        windowManager.addView(view, params)
        panelView = view
        panelAttached = true
    }

    private fun hidePanel() {
        val view = panelView ?: return
        if (panelAttached) {
            try {
                windowManager.removeView(view)
            } catch (_: IllegalArgumentException) {
                panelAttached = false
            }
        }
        panelView = null
        panelAttached = false
    }

    fun destroy() {
        hidePanel()
        val view = handleView
        if (view != null && handleAttached) {
            try {
                windowManager.removeView(view)
            } catch (_: IllegalArgumentException) {
                handleAttached = false
            }
        }
        handleView = null
        handleAttached = false
    }

    private fun dp(value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }
}
