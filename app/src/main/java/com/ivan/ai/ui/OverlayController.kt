package com.ivan.ai.ui

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ivan.ai.R
import com.ivan.ai.model.AvatarState
import com.ivan.ai.model.ChatMessage
import kotlin.math.hypot

class OverlayController(private val context: Context) {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val inflater = LayoutInflater.from(context)
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())

    private var handleView: View? = null
    private var handleParams: WindowManager.LayoutParams? = null
    private var panelView: View? = null
    private var panelAttached = false
    private var handleAttached = false
    private var handleIsOnLeft = preferences.getBoolean(KEY_HANDLE_LEFT, false)
    private var handleY = preferences.getInt(KEY_HANDLE_Y, 0)
    private var avatarState = AvatarState.IDLE
    private var soundEnabled = true
    private var internetMode = true
    private var stateResetRunnable: Runnable? = null

    private var downRawX = 0f
    private var downRawY = 0f
    private var downWindowX = 0
    private var downWindowY = 0
    private var isDragging = false

    fun showHandle() {
        if (handleAttached) return

        val view = inflater.inflate(R.layout.view_overlay_handle, null)
        view.setOnClickListener { togglePanel() }

        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels
        val handleWidth = dp(HANDLE_WIDTH_DP)
        val handleHeight = dp(HANDLE_HEIGHT_DP)
        val maxY = (screenHeight - handleHeight).coerceAtLeast(0)
        handleY = handleY.coerceIn(0, maxY)

        val params = WindowManager.LayoutParams(
            handleWidth,
            handleHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = if (handleIsOnLeft) 0 else (screenWidth - handleWidth).coerceAtLeast(0)
            y = handleY
        }

        view.setOnTouchListener { touchedView, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    downWindowX = params.x
                    downWindowY = params.y
                    isDragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val deltaX = event.rawX - downRawX
                    val deltaY = event.rawY - downRawY
                    if (!isDragging && hypot(deltaX.toDouble(), deltaY.toDouble()) >= dp(DRAG_THRESHOLD_DP)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        val currentScreenWidth = context.resources.displayMetrics.widthPixels
                        val currentScreenHeight = context.resources.displayMetrics.heightPixels
                        params.x = (downWindowX + deltaX.toInt())
                            .coerceIn(0, (currentScreenWidth - handleWidth).coerceAtLeast(0))
                        params.y = (downWindowY + deltaY.toInt())
                            .coerceIn(0, (currentScreenHeight - handleHeight).coerceAtLeast(0))
                        windowManager.updateViewLayout(touchedView, params)
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        snapHandleToNearestEdge(view, params)
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        touchedView.performClick()
                    }
                    isDragging = false
                    true
                }

                else -> true
            }
        }

        windowManager.addView(view, params)
        handleView = view
        handleParams = params
        handleAttached = true
        updateAvatarState(AvatarState.IDLE)
    }

    private fun snapHandleToNearestEdge(view: View, params: WindowManager.LayoutParams) {
        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels
        val handleWidth = params.width
        val handleHeight = params.height
        val centerX = params.x + handleWidth / 2

        handleIsOnLeft = centerX < screenWidth / 2
        params.x = if (handleIsOnLeft) 0 else (screenWidth - handleWidth).coerceAtLeast(0)
        params.y = params.y.coerceIn(0, (screenHeight - handleHeight).coerceAtLeast(0))
        handleY = params.y
        windowManager.updateViewLayout(view, params)
        preferences.edit()
            .putBoolean(KEY_HANDLE_LEFT, handleIsOnLeft)
            .putInt(KEY_HANDLE_Y, handleY)
            .apply()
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
        val collapseButton = view.findViewById<Button>(R.id.collapseButton)
        val microphoneButton = view.findViewById<Button>(R.id.microphoneButton)
        val soundButton = view.findViewById<Button>(R.id.soundButton)
        val modeButton = view.findViewById<Button>(R.id.modeButton)
        val adapter = ChatAdapter().apply {
            addMessage(ChatMessage(context.getString(R.string.welcome_message)))
        }

        recyclerView.layoutManager = LinearLayoutManager(context)
        recyclerView.adapter = adapter

        soundButton.text = soundButtonLabel()
        modeButton.text = modeButtonLabel()
        soundButton.setOnClickListener {
            soundEnabled = !soundEnabled
            soundButton.text = soundButtonLabel()
        }
        modeButton.setOnClickListener {
            internetMode = !internetMode
            modeButton.text = modeButtonLabel()
        }
        microphoneButton.setOnClickListener {
            updateAvatarState(
                if (avatarState == AvatarState.LISTENING) AvatarState.IDLE
                else AvatarState.LISTENING
            )
        }

        sendButton.setOnClickListener {
            val message = input.text.toString().trim()
            if (message.isNotEmpty()) {
                adapter.addMessage(ChatMessage(message, isFromUser = true))
                recyclerView.scrollToPosition(adapter.itemCount - 1)
                input.text.clear()
                updateAvatarState(AvatarState.THINKING)
                scheduleDemoReply(adapter, recyclerView)
            }
        }
        collapseButton.setOnClickListener { hidePanel() }

        val screenWidth = context.resources.displayMetrics.widthPixels
        val screenHeight = context.resources.displayMetrics.heightPixels
        val panelWidth = dp(PANEL_WIDTH_DP).coerceAtMost(screenWidth)
        val panelHeight = dp(PANEL_HEIGHT_DP).coerceAtMost(screenHeight)
        val handleWidth = dp(HANDLE_WIDTH_DP)
        val margin = dp(PANEL_MARGIN_DP)
        val panelX = if (handleIsOnLeft) {
            (handleWidth + margin).coerceAtMost((screenWidth - panelWidth).coerceAtLeast(0))
        } else {
            (screenWidth - panelWidth - handleWidth - margin).coerceAtLeast(0)
        }
        val panelY = ((screenHeight - panelHeight) / 2).coerceAtLeast(0)

        val params = WindowManager.LayoutParams(
            panelWidth,
            panelHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = panelX
            y = panelY
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        windowManager.addView(view, params)
        panelView = view
        panelAttached = true
        updateAvatarState(avatarState)
    }

    private fun scheduleDemoReply(adapter: ChatAdapter, recyclerView: RecyclerView) {
        stateResetRunnable?.let(handler::removeCallbacks)
        val replyRunnable = Runnable {
            if (!panelAttached) return@Runnable
            adapter.addMessage(ChatMessage(context.getString(R.string.local_demo_reply)))
            recyclerView.scrollToPosition(adapter.itemCount - 1)
            updateAvatarState(AvatarState.SPEAKING)
            val idleRunnable = Runnable {
                if (panelAttached) updateAvatarState(AvatarState.IDLE)
                stateResetRunnable = null
            }
            stateResetRunnable = idleRunnable
            handler.postDelayed(idleRunnable, SPEAKING_DURATION_MS)
        }
        stateResetRunnable = replyRunnable
        handler.postDelayed(replyRunnable, THINKING_DURATION_MS)
    }

    private fun soundButtonLabel(): String =
        if (soundEnabled) context.getString(R.string.sound_enabled)
        else context.getString(R.string.sound_disabled)

    private fun modeButtonLabel(): String =
        if (internetMode) context.getString(R.string.mode_internet)
        else context.getString(R.string.mode_offline)

    private fun updateAvatarState(state: AvatarState) {
        avatarState = state
        handleView?.findViewById<CharacterAvatarView>(R.id.handleAvatar)?.avatarState = state
        panelView?.findViewById<CharacterAvatarView>(R.id.headerAvatar)?.avatarState = state
        panelView?.findViewById<TextView>(R.id.avatarStateLabel)?.text = when (state) {
            AvatarState.IDLE -> context.getString(R.string.avatar_state_idle)
            AvatarState.LISTENING -> context.getString(R.string.avatar_state_listening)
            AvatarState.THINKING -> context.getString(R.string.avatar_state_thinking)
            AvatarState.SPEAKING -> context.getString(R.string.avatar_state_speaking)
        }
    }

    private fun hidePanel() {
        stateResetRunnable?.let(handler::removeCallbacks)
        stateResetRunnable = null
        updateAvatarState(AvatarState.IDLE)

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
        handleParams = null
        handleAttached = false
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val PREFERENCES_NAME = "ivan_overlay_preferences"
        private const val KEY_HANDLE_LEFT = "handle_left"
        private const val KEY_HANDLE_Y = "handle_y"
        private const val HANDLE_WIDTH_DP = 64
        private const val HANDLE_HEIGHT_DP = 76
        private const val DRAG_THRESHOLD_DP = 10
        private const val PANEL_WIDTH_DP = 340
        private const val PANEL_HEIGHT_DP = 560
        private const val PANEL_MARGIN_DP = 8
        private const val THINKING_DURATION_MS = 1_500L
        private const val SPEAKING_DURATION_MS = 2_000L
    }
}
