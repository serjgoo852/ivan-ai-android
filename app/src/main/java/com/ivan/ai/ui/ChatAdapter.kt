package com.ivan.ai.ui

import android.view.Gravity
import android.content.Context
import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.graphics.Rect
import android.view.WindowManager
import android.graphics.PixelFormat
import android.net.Uri
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.widget.Button
import android.widget.SeekBar
import android.media.AudioManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.ivan.ai.plugins.catalog.InstalledPluginStore
import com.ivan.ai.plugins.catalog.PluginPackage
import com.ivan.ai.plugins.core.PluginPreferences
import com.ivan.ai.plugins.radio.RadioPlaybackState
import com.ivan.ai.plugins.radio.RadioPlugin
import com.ivan.ai.plugins.radio.RadioPluginBridge
import com.ivan.ai.plugins.toys.ToyGameCardView
import com.ivan.ai.plugins.toys.ToyGameRuntime
import com.ivan.ai.plugins.toys.ToysPlugin
import com.ivan.ai.plugins.notes.NotesStateFlow
import com.ivan.ai.plugins.notes.NotesPackage
import com.ivan.ai.plugins.notes.NotesStore
import com.ivan.ai.plugins.timers.TimerStateFlow
import com.ivan.ai.plugins.timers.TimerEngine
import com.ivan.ai.plugins.timers.TimerCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import com.ivan.ai.AppLanguage
import com.ivan.ai.R
import com.ivan.ai.model.AvatarState
import com.ivan.ai.model.ChatMessage
import com.ivan.ai.model.ChatMessageType
import com.ivan.ai.text.LinkTextParser

class ChatAdapter(
    private val messages: MutableList<ChatMessage> = mutableListOf(),
    private val onLinkClick: ((String) -> Unit)? = null,
    private val onRepeatMessage: ((String) -> Unit)? = null,
    private val onReplaySpeech: ((String) -> Unit)? = null,
    private val onRadioAction: ((String) -> Unit)? = null,
    private val onOpenRadioWindow: (() -> Unit)? = null,
    private val onOpenNotes: (() -> Unit)? = null,
    private val onNotesCardRemoved: (() -> Unit)? = null,
    private val onFullscreenVisibilityChanged: ((Boolean) -> Unit)? = null
) : RecyclerView.Adapter<ChatAdapter.MessageViewHolder>() {

    private var avatarState: AvatarState = AvatarState.IDLE
    private var onImageClick: ((String) -> Unit)? = null
    private var radioScope: CoroutineScope? = null
    private var radioStateJob: Job? = null
    private var notesStateJob: Job? = null
    private var timerStateJob: Job? = null
    private var gameStateJob: Job? = null
    private var installedPlugins: InstalledPluginStore? = null
    private var fullscreenGameOverlay: View? = null
    private var fullscreenGameWindowManager: WindowManager? = null
    private var fullscreenGameCard: ToyGameCardView? = null
    private var fullscreenGameOriginalParent: ViewGroup? = null
    private var fullscreenGameOriginalIndex: Int = -1
    private var fullscreenGameOriginalParams: ViewGroup.LayoutParams? = null
    private var fullscreenGameId: String? = null
    private var fullscreenConfigCallback: ComponentCallbacks? = null
    private var pendingFullscreenLaunch: Runnable? = null
    private var fullscreenVisibilitySuppressed = false
    private val gameAttachmentState = FullscreenGameAttachmentState()
    private var pluginPreferences: PluginPreferences? = null

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        gameAttachmentState.onRecyclerAttached()
        super.onAttachedToRecyclerView(recyclerView)
        NotesStore(recyclerView.context)
        installedPlugins = InstalledPluginStore(recyclerView.context)
        pluginPreferences = PluginPreferences(recyclerView.context)
        messages.lastOrNull { it.type == ChatMessageType.GAME }?.let { saved ->
            val gameId = when (saved.content) {
                "tetris" -> com.ivan.ai.plugins.toys.ToyGameId.TETRIS
                "wolf_eggs" -> com.ivan.ai.plugins.toys.ToyGameId.WOLF_EGGS
                else -> null
            }
            if (gameId != null && isPluginCardInstalled(ChatMessageType.GAME) && ToyGameRuntime.state.value == null) {
                ToyGameRuntime.start(recyclerView.context, gameId)
            }
        }
        pruneUninstalledPluginCards(notify = false)
        radioScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        radioScope = scope
         RadioPlaybackState.setInstalled(
            java.io.File(recyclerView.context.filesDir, "ivan_plugins/builtin.radio.json").isFile
        )
        radioStateJob = scope.launch {
            RadioPlaybackState.state.collect { snapshot ->
                val position = messages.indexOfLast { it.type == ChatMessageType.RADIO }
                if (!snapshot.installed) {
                    removePluginCards(ChatMessageType.RADIO)
                } else if (position >= 0) {
                    notifyItemChanged(position)
                }
            }
        }
        timerStateJob = scope.launch {
            TimerStateFlow.timers.collect { snapshots ->
                val position = messages.indexOfLast { it.type == ChatMessageType.TIMERS }
                if (snapshots.isEmpty()) {
                    removePluginCards(ChatMessageType.TIMERS)
                } else if (position >= 0) notifyItemChanged(position)
                else upsertTimersCard()
            }
        }
        gameStateJob = scope.launch {
            ToyGameRuntime.state.collect { snapshot ->
                // ToyGameCardView observes the runtime directly. Rebinding the RecyclerView
                // every 260 ms interrupts touch handling and resets button listeners.
                if (snapshot == null && messages.none { it.type == ChatMessageType.GAME && it.content == "spider_solitaire" }) removePluginCards(ChatMessageType.GAME)
            }
        }
        notesStateJob = scope.launch {
            NotesStateFlow.state.collect { snapshot ->
                val position = messages.indexOfLast { it.type == ChatMessageType.NOTES }
                if (!snapshot.installed) removePluginCards(ChatMessageType.NOTES)
                else if (position >= 0) notifyItemChanged(position)
            }
        }
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        pendingFullscreenLaunch?.let(recyclerView::removeCallbacks)
        pendingFullscreenLaunch = null
        radioStateJob?.cancel()
        notesStateJob?.cancel()
        timerStateJob?.cancel()
        gameStateJob?.cancel()
        radioScope?.cancel()
        radioStateJob = null
        notesStateJob = null
        timerStateJob = null
        gameStateJob = null
        radioScope = null
        // Keep the engine only while its fullscreen host is genuinely visible. If the panel
        // collapses during fullscreen play, the fullscreen close path must dispose the game
        // instead of restoring its card into a RecyclerView that is no longer on screen.
        if (gameAttachmentState.onRecyclerDetached(fullscreenGameOverlay != null)) {
            ToyGameRuntime.close()
        }
        super.onDetachedFromRecyclerView(recyclerView)
    }

    fun setOnImageClickListener(listener: (String) -> Unit) { onImageClick = listener }

    override fun getItemViewType(position: Int): Int {
        return when (messages[position].type) {
            ChatMessageType.TEXT -> VIEW_TYPE_TEXT
            ChatMessageType.IMAGE -> VIEW_TYPE_IMAGE
            ChatMessageType.WEB -> VIEW_TYPE_WEB
            ChatMessageType.RADIO -> VIEW_TYPE_RADIO
            ChatMessageType.NOTES -> VIEW_TYPE_NOTES
            ChatMessageType.TIMERS -> VIEW_TYPE_TIMERS
            ChatMessageType.GAME -> VIEW_TYPE_GAME
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MessageViewHolder {
        val layoutId = when (viewType) {
            VIEW_TYPE_IMAGE -> R.layout.item_chat_image
            VIEW_TYPE_WEB -> R.layout.item_chat_web
            VIEW_TYPE_RADIO -> R.layout.item_chat_radio
            VIEW_TYPE_NOTES -> R.layout.item_chat_notes
            VIEW_TYPE_TIMERS -> R.layout.item_chat_timers
            VIEW_TYPE_GAME -> R.layout.item_chat_game
            else -> R.layout.item_chat_text
        }
        val view = LayoutInflater.from(AppLanguage.wrap(parent.context)).inflate(layoutId, parent, false)
        return MessageViewHolder(view)
    }

    override fun onBindViewHolder(holder: MessageViewHolder, position: Int) {
        val message = messages[position]
        if (message.type in PLUGIN_CARD_TYPES && !isPluginCardInstalled(message.type)) {
            holder.itemView.visibility = View.GONE
            return
        }
        holder.itemView.visibility = View.VISIBLE
        if (message.type == ChatMessageType.GAME) {
            holder.toyGameCard?.bind(message.content, close = {
                closeGameCard()
            }, fullscreen = false, onFullscreen = {
                holder.toyGameCard?.let { showToyFullscreen(holder.itemView.context, message.content, it) }
            })
            return
        }
        if (message.type == ChatMessageType.RADIO) {
            bindRadioCard(holder)
            return
        }
        if (message.type == ChatMessageType.NOTES) {
            bindNotesCard(holder)
            return
        }
        if (message.type == ChatMessageType.TIMERS) {
            bindTimersCard(holder)
            return
        }
        val localized = AppLanguage.wrap(holder.itemView.context)
        val parsedText = LinkTextParser.parse(message.content)
        val displayText = SpannableStringBuilder(
            if (message.type == ChatMessageType.IMAGE) "" else parsedText.text
        )
        if (onLinkClick != null && message.type != ChatMessageType.IMAGE) {
            parsedText.links.forEach { link ->
                displayText.setSpan(
                    object : ClickableSpan() {
                        override fun onClick(widget: View) {
                            onLinkClick.invoke(link.url)
                        }
                    },
                    link.start,
                    link.endExclusive,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        holder.typeLabel?.text = when (message.type) {
            ChatMessageType.TEXT -> ""
            ChatMessageType.IMAGE -> localized.getString(R.string.image_message_label)
            ChatMessageType.WEB -> localized.getString(R.string.web_message_label)
            ChatMessageType.RADIO -> localized.getString(R.string.plugin_radio_name)
            ChatMessageType.NOTES -> localized.getString(R.string.plugin_notes_card_title)
            ChatMessageType.TIMERS -> localized.getString(R.string.plugin_timers_name)
            ChatMessageType.GAME -> localized.getString(R.string.plugin_toys_name)
        }
        holder.imagePreview?.apply {
            if (message.type == ChatMessageType.IMAGE) {
                visibility = View.VISIBLE
                setImageURI(Uri.parse(message.content))
                setOnClickListener { onImageClick?.invoke(message.content) }
                isClickable = true
            } else {
                setImageDrawable(null)
                setOnClickListener(null)
                isClickable = false
                visibility = View.GONE
            }
        }
        holder.messageText.visibility = if (
            message.type == ChatMessageType.IMAGE
        ) View.GONE else View.VISIBLE
        holder.messageText.text = displayText
        holder.messageText.setTextIsSelectable(true)
        // Provide an explicit Copy command in Android's native text-selection toolbar.
        // This keeps copying available even on devices where the default selection
        // toolbar omits the action for selectable TextViews inside RecyclerView.
        holder.messageText.customSelectionActionModeCallback =
            object : android.view.ActionMode.Callback {
                override fun onCreateActionMode(
                    mode: android.view.ActionMode,
                    menu: android.view.Menu
                ): Boolean {
                    menu.add(
                        android.view.Menu.NONE,
                        android.R.id.copy,
                        android.view.Menu.NONE,
                        localized.getString(android.R.string.copy)
                    )
                    return true
                }

                override fun onPrepareActionMode(
                    mode: android.view.ActionMode,
                    menu: android.view.Menu
                ): Boolean = true

                override fun onActionItemClicked(
                    mode: android.view.ActionMode,
                    item: android.view.MenuItem
                ): Boolean {
                    if (item.itemId != android.R.id.copy) return false
                    val start = holder.messageText.selectionStart
                    val end = holder.messageText.selectionEnd
                    if (start < 0 || end <= start) return false
                    val selected = holder.messageText.text.subSequence(start, end).toString()
                    val clipboard = holder.itemView.context.getSystemService(
                        Context.CLIPBOARD_SERVICE
                    ) as? android.content.ClipboardManager ?: return false
                    clipboard.setPrimaryClip(
                        android.content.ClipData.newPlainText("Ivan AI", selected)
                    )
                    mode.finish()
                    return true
                }

                override fun onDestroyActionMode(mode: android.view.ActionMode) = Unit
            }
        holder.repeatButton?.apply {
            text = localized.getString(R.string.chat_repeat)
            visibility = if (message.isFromUser && message.type == ChatMessageType.TEXT && onRepeatMessage != null) View.VISIBLE else View.GONE
            setOnClickListener { onRepeatMessage?.invoke(message.content) }
        }
        holder.replaySpeechButton?.apply {
            text = "🔇"
            contentDescription = localized.getString(R.string.chat_listen)
            visibility = if (!message.isFromUser && onReplaySpeech != null) View.VISIBLE else View.GONE
            setOnClickListener { onReplaySpeech?.invoke(message.content) }
        }
        holder.copyMessageButton?.apply {
            contentDescription = localized.getString(android.R.string.copy)
            visibility = if (!message.isFromUser && message.content.isNotBlank()) View.VISIBLE else View.GONE
            setOnClickListener {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? android.content.ClipboardManager
                if (clipboard != null) {
                    clipboard.setPrimaryClip(
                        android.content.ClipData.newPlainText("Ivan AI", message.content)
                    )
                    Toast.makeText(context, localized.getString(android.R.string.copy), Toast.LENGTH_SHORT).show()
                }
            }
        }

        // Keep long-press text selection enabled for ordinary messages. Assigning
        // null here overrides the selection movement method installed by
        // setTextIsSelectable(true), which prevents users from selecting/copying replies.
        // Keep Android's text-selection movement method for every message.
        // Link taps are handled by the touch listener below so LinkMovementMethod
        // cannot replace the selection/copy toolbar on long press.
        holder.messageText.movementMethod = android.text.method.ArrowKeyMovementMethod.getInstance()
        holder.messageText.linksClickable = false

        // Floating overlay + RecyclerView can intercept TextView link taps on some
        // Android builds. Handle taps on the actual span directly, while leaving
        // all non-link touches available for normal RecyclerView scrolling.
        var pressedLink: ClickableSpan? = null
        holder.messageText.setOnTouchListener { touchedView, event ->
            val textView = touchedView as TextView
            val layout = textView.layout

            fun linkAt(x: Float, y: Float): ClickableSpan? {
                if (layout == null) return null
                val textX = (x - textView.totalPaddingLeft + textView.scrollX).toInt()
                val textY = (y - textView.totalPaddingTop + textView.scrollY).toInt()
                if (textX < 0 || textY < 0 || textY >= layout.height) return null
                val line = layout.getLineForVertical(textY)
                val offset = layout.getOffsetForHorizontal(line, textX.toFloat())
                return displayText.getSpans(
                    offset,
                    offset,
                    ClickableSpan::class.java
                ).firstOrNull()
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressedLink = linkAt(event.x, event.y)
                    if (pressedLink != null) {
                        textView.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    pressedLink != null
                }
                MotionEvent.ACTION_UP -> {
                    val downLink = pressedLink
                    pressedLink = null
                    if (downLink != null) {
                        val upLink = linkAt(event.x, event.y)
                        if (upLink === downLink) upLink.onClick(textView)
                        true
                    } else {
                        false
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    val wasPressed = pressedLink != null
                    pressedLink = null
                    wasPressed
                }
                else -> pressedLink != null
            }
        }
        holder.messageText.textAlignment = if (message.isFromUser) {
            View.TEXT_ALIGNMENT_TEXT_END
        } else {
            View.TEXT_ALIGNMENT_TEXT_START
        }
        holder.messageAvatar?.let { avatar ->
            avatar.visibility = if (message.isFromUser) View.GONE else View.VISIBLE
            avatar.avatarState = avatarState
            holder.messageRow?.gravity = if (message.isFromUser) Gravity.END else Gravity.START
            avatar.contentDescription =
                localized.getString(R.string.avatar_description)
        }
    }

    private fun bindRadioCard(holder: MessageViewHolder) {
        val snapshot = RadioPlaybackState.state.value
        val context = holder.itemView.context
        val localized = AppLanguage.wrap(context)
        holder.radioHeader?.text = localized.getString(R.string.radio_card_title)
        holder.radioHeader?.setTextColor(0xFF8FD9D0.toInt())
        holder.radioStation?.text = snapshot.stationName.ifBlank { localized.getString(R.string.radio_card_title) }
        val label = when (snapshot.state) {
            RadioPluginBridge.STATUS_PLAYING -> localized.getString(R.string.radio_status_playing)
            RadioPluginBridge.STATUS_CONNECTING, RadioPluginBridge.STATUS_BUFFERING -> localized.getString(R.string.radio_status_connecting)
            RadioPluginBridge.STATUS_PAUSED -> localized.getString(R.string.radio_status_paused)
            RadioPluginBridge.STATUS_ERROR -> localized.getString(R.string.radio_status_error)
            else -> localized.getString(R.string.radio_status_stopped)
        }
        holder.radioStatus?.text = label
        holder.radioDetail?.text = if (snapshot.state == RadioPluginBridge.STATUS_ERROR) {
            sanitizeRadioError(snapshot.detail.ifBlank { localized.getString(R.string.ui_reason_unspecified) }, localized.getString(R.string.ui_radio_stream_link_label))
        } else snapshot.detail
        holder.radioStatus?.setTextColor(when (snapshot.state) {
            RadioPluginBridge.STATUS_PLAYING -> 0xFF8FE3C0.toInt()
            RadioPluginBridge.STATUS_ERROR -> 0xFFFFC078.toInt()
            else -> 0xFFB8D7E3.toInt()
        })
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        holder.radioVolume?.let { seek ->
            if (audioManager != null) {
                val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVolume)
                seek.max = maxVolume
                seek.progressTintList = android.content.res.ColorStateList.valueOf(0xFF48C9B0.toInt())
                seek.thumbTintList = android.content.res.ColorStateList.valueOf(0xFFB8F2E6.toInt())
                if (!seek.isPressed) seek.progress = currentVolume
                holder.radioVolumeLabel?.text = localized.getString(
                    R.string.radio_volume_percent,
                    (currentVolume * 100 / maxVolume)
                )
                seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                        holder.radioVolumeLabel?.text = localized.getString(
                            R.string.radio_volume_percent,
                            (progress * 100 / maxVolume)
                        )
                        if (fromUser) runCatching {
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                        }
                    }
                    override fun onStartTrackingTouch(bar: SeekBar?) = Unit
                    override fun onStopTrackingTouch(bar: SeekBar?) = Unit
                })
            }
        }
        holder.radioPrevious?.setDebouncedClickListener {
            onRadioAction?.invoke(RadioPluginBridge.ACTION_PREVIOUS)
                ?: runCatching { RadioPluginBridge.send(context, RadioPluginBridge.ACTION_PREVIOUS) }
        }
        holder.radioPrevious?.text = localized.getString(R.string.radio_previous)
        holder.radioStop?.text = localized.getString(R.string.radio_stop)
        holder.radioNext?.text = localized.getString(R.string.radio_next)
        holder.radioPlayPause?.text = localized.getString(if (snapshot.state == RadioPluginBridge.STATUS_PLAYING) R.string.radio_pause else R.string.radio_start)
        holder.radioPlayPause?.isSelected = snapshot.state == RadioPluginBridge.STATUS_PLAYING
        holder.radioPlayPause?.backgroundTintList = android.content.res.ColorStateList.valueOf(
            if (snapshot.state == RadioPluginBridge.STATUS_PLAYING) 0xFF168B83.toInt() else 0xFF31566D.toInt()
        )
        holder.radioPlayPause?.setDebouncedClickListener {
            val action = if (RadioPlaybackState.state.value.state == RadioPluginBridge.STATUS_PLAYING)
                RadioPluginBridge.ACTION_PAUSE else RadioPluginBridge.ACTION_RESUME
            onRadioAction?.invoke(action) ?: runCatching { RadioPluginBridge.send(context, action) }
        }
        holder.radioStop?.setDebouncedClickListener {
            onRadioAction?.invoke(RadioPluginBridge.ACTION_STOP)
                ?: runCatching { RadioPluginBridge.send(context, RadioPluginBridge.ACTION_STOP) }
        }
        holder.radioNext?.setDebouncedClickListener {
            onRadioAction?.invoke(RadioPluginBridge.ACTION_NEXT)
                ?: runCatching { RadioPluginBridge.send(context, RadioPluginBridge.ACTION_NEXT) }
        }
        holder.radioOpen?.text = localized.getString(R.string.radio_open_window)
        holder.radioOpen?.setDebouncedClickListener { onOpenRadioWindow?.invoke() }
        holder.radioClose?.text = localized.getString(R.string.radio_close_card)
        holder.radioClose?.setDebouncedClickListener {
            removePluginCards(ChatMessageType.RADIO)
        }
        holder.radioFullscreen?.text = localized.getString(R.string.ui_fullscreen)
        holder.radioFullscreen?.setDebouncedClickListener {
            if (onOpenRadioWindow != null) onOpenRadioWindow.invoke()
            else Toast.makeText(context, AppLanguage.wrap(context).getString(R.string.ui_radio_window_unavailable), Toast.LENGTH_LONG).show()
        }
    }

    fun launchGameFullscreenFromPlugin(gameId: String, recycler: RecyclerView) {
        if (gameId !in setOf("tetris", "wolf_eggs", "spider_solitaire")) return
        pendingFullscreenLaunch?.let(recycler::removeCallbacks)
        pendingFullscreenLaunch = null

        // Scroll once, then allow a small number of frame callbacks for RecyclerView
        // to attach the newly inserted holder. Re-scrolling on every frame caused
        // unnecessary layout work while the chat was still settling.
        val position = messages.indexOfLast {
            it.type == ChatMessageType.GAME && it.content == gameId
        }
        if (position < 0) {
            android.util.Log.e("IvanToyFullscreen", "OPEN_FAILED: game card message missing for $gameId")
            return
        }
        recycler.scrollToPosition(position)

        val launchAttempt = object : Runnable {
            private var attempts = 0

            override fun run() {
                if (pendingFullscreenLaunch !== this || !recycler.isAttachedToWindow || !recycler.isShown) {
                    if (pendingFullscreenLaunch === this) pendingFullscreenLaunch = null
                    return
                }
                val currentPosition = messages.indexOfLast {
                    it.type == ChatMessageType.GAME && it.content == gameId
                }
                if (currentPosition < 0) {
                    pendingFullscreenLaunch = null
                    android.util.Log.e("IvanToyFullscreen", "OPEN_FAILED: game card message missing for $gameId")
                    return
                }
                val holder = recycler.findViewHolderForAdapterPosition(currentPosition) as? MessageViewHolder
                val card = holder?.toyGameCard
                if (card != null && card.isAttachedToWindow && card.parent != null) {
                    pendingFullscreenLaunch = null
                    showToyFullscreen(holder.itemView.context, gameId, card)
                    return
                }

                attempts += 1
                if (attempts < 8) {
                    recycler.postOnAnimation(this)
                } else {
                    pendingFullscreenLaunch = null
                    android.util.Log.e(
                        "IvanToyFullscreen",
                        "OPEN_FAILED: game card holder not attached after $attempts frame checks for $gameId"
                    )
                }
            }
        }
        pendingFullscreenLaunch = launchAttempt
        recycler.post(launchAttempt)
    }

    private fun showToyFullscreen(context: Context, gameId: String, card: ToyGameCardView) {
        if (fullscreenGameOverlay != null) return
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (windowManager == null) {
            Toast.makeText(context, AppLanguage.wrap(context).getString(R.string.ui_game_window_manager_unavailable), Toast.LENGTH_LONG).show()
            android.util.Log.e("IvanToyFullscreen", "OPEN_FAILED: WindowManager unavailable")
            return
        }
        val parent = card.parent as? ViewGroup
        if (parent == null) {
            Toast.makeText(context, AppLanguage.wrap(context).getString(R.string.ui_game_reparent_failed), Toast.LENGTH_LONG).show()
            android.util.Log.e("IvanToyFullscreen", "OPEN_FAILED: game card has no parent")
            return
        }
        val originalIndex = parent.indexOfChild(card)
        val originalParams = card.layoutParams
        var root: LinearLayout? = null
        try {
            onFullscreenVisibilityChanged?.invoke(true)
            fullscreenVisibilitySuppressed = onFullscreenVisibilityChanged != null
            fullscreenGameOriginalParent = parent
            fullscreenGameOriginalIndex = originalIndex
            fullscreenGameOriginalParams = originalParams
            fullscreenGameCard = card
            fullscreenGameId = gameId
            parent.removeView(card)

            val fullscreenRoot = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xFF10263F.toInt())
                isFocusable = true
                isFocusableInTouchMode = true
                setOnApplyWindowInsetsListener { view, insets ->
                    val left: Int
                    val top: Int
                    val right: Int
                    val bottom: Int
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                        val safe = insets.getInsets(android.view.WindowInsets.Type.displayCutout())
                        val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                        left = maxOf(safe.left, bars.left)
                        top = maxOf(safe.top, bars.top)
                        right = maxOf(safe.right, bars.right)
                        bottom = maxOf(safe.bottom, bars.bottom)
                    } else {
                        val cutout = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) insets.displayCutout else null
                        left = maxOf(cutout?.safeInsetLeft ?: 0, insets.systemWindowInsetLeft)
                        top = maxOf(cutout?.safeInsetTop ?: 0, insets.systemWindowInsetTop)
                        right = maxOf(cutout?.safeInsetRight ?: 0, insets.systemWindowInsetRight)
                        bottom = maxOf(cutout?.safeInsetBottom ?: 0, insets.systemWindowInsetBottom)
                    }
                    view.setPadding(left, top, right, bottom)
                    insets
                }
            }
            root = fullscreenRoot
            fullscreenGameOverlay = fullscreenRoot
            fullscreenGameWindowManager = windowManager

            val topBar = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6))
            }
            topBar.addView(TextView(context).apply {
                text = when (gameId) {
                    "tetris" -> AppLanguage.wrap(context).getString(R.string.ui_toys_tetris)
                    "spider_solitaire" -> if (AppLanguage.current(context) == "en") "Spider Solitaire" else "Пасьянс Паук"
                    else -> AppLanguage.wrap(context).getString(R.string.ui_toys_wolf_eggs)
                }
                textSize = 17f
                setTextColor(0xFFFFFFFF.toInt())
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, dp(context, 48), 1f))
            topBar.addView(Button(context).apply {
                text = AppLanguage.wrap(context).getString(R.string.ui_collapse)
                isAllCaps = false
                setSingleLine(true)
                setOnClickListener { closeFullscreenGameOverlay(fullscreenRoot, restoreCard = true) }
            }, LinearLayout.LayoutParams(dp(context, 100), dp(context, 44)))
            topBar.addView(Button(context).apply {
                text = AppLanguage.wrap(context).getString(R.string.plugins_close)
                isAllCaps = false
                setSingleLine(true)
                setOnClickListener { closeGameCard() }
            }, LinearLayout.LayoutParams(dp(context, 88), dp(context, 44)).apply {
                marginStart = dp(context, 6)
            })
            fullscreenRoot.addView(topBar, LinearLayout.LayoutParams(-1, -2))

            // The game card occupies the remaining fullscreen height directly.
            // A ScrollView here allowed the card's fixed controls to scroll off-screen
            // and made taps appear to be ignored on compact displays.
            fullscreenRoot.addView(card, LinearLayout.LayoutParams(-1, 0, 1f))
            card.bind(gameId, close = {
                closeGameCard()
            }, fullscreen = true, onFullscreen = {
                closeFullscreenGameOverlay(fullscreenRoot, restoreCard = true)
            })
            fullscreenRoot.setOnKeyListener { _, keyCode, event ->
                if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
                    closeFullscreenGameOverlay(fullscreenRoot, restoreCard = true)
                    true
                } else false
            }

            // MATCH_PARENT lets WindowManager recalculate the overlay bounds after
            // every display rotation. Fixed pixel dimensions captured at launch leave
            // the old portrait window behind when the device turns to landscape.
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_FULLSCREEN,
                PixelFormat.OPAQUE
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            fullscreenRoot.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            windowManager.addView(fullscreenRoot, params)
            registerFullscreenConfigCallback(context.applicationContext, fullscreenRoot, windowManager)
            applyFullscreenWindowState(fullscreenRoot, windowManager)
            android.util.Log.i("IvanToyFullscreen", "OPENED game=$gameId reusedCard=true transition=atomic")
        } catch (error: Exception) {
            val failedRoot = root
            val removed = failedRoot?.let { removeFullscreenOverlay(it, windowManager) } ?: true
            if (removed) {
                restoreFullscreenGameCard(context)
                fullscreenGameOverlay = null
                fullscreenGameWindowManager = null
            } else {
                // Even a failed open must not leave a full-screen touchable window behind.
                fullscreenGameOverlay = failedRoot
                fullscreenGameWindowManager = windowManager
                fullscreenGameCard?.dispose()
                ToyGameRuntime.close()
                gameAttachmentState.onFullscreenClosed()
            }
            restoreFullscreenVisibility()
            android.util.Log.e("IvanToyFullscreen", "OPEN_FAILED game=$gameId", error)
            Toast.makeText(context, AppLanguage.wrap(context).getString(R.string.ui_game_fullscreen_open_failed, error.localizedMessage ?: error.javaClass.simpleName), Toast.LENGTH_LONG).show()
        }
    }

    private fun registerFullscreenConfigCallback(context: Context, root: View, manager: WindowManager) {
        unregisterFullscreenConfigCallback()
        val callback = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                root.post {
                    if (fullscreenGameOverlay !== root) return@post
                    // Keep the same game view and reapply fullscreen window state after rotation.
                    applyFullscreenWindowState(root, manager)
                }
            }
            override fun onLowMemory() = Unit
        }
        fullscreenConfigCallback = callback
        context.registerComponentCallbacks(callback)
    }

    private fun unregisterFullscreenConfigCallback() {
        val callback = fullscreenConfigCallback ?: return
        fullscreenConfigCallback = null
        runCatching {
            fullscreenGameCard?.context?.applicationContext?.unregisterComponentCallbacks(callback)
        }
    }

    private fun applyFullscreenWindowState(root: View, manager: WindowManager) {
        val params = root.layoutParams as? WindowManager.LayoutParams ?: return
        params.width = WindowManager.LayoutParams.MATCH_PARENT
        params.height = WindowManager.LayoutParams.MATCH_PARENT
        params.flags = params.flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        root.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        try {
            if (root.isAttachedToWindow) manager.updateViewLayout(root, params)
            else manager.addView(root, params)
            root.requestApplyInsets()
            root.requestLayout()
            root.requestFocus()
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                root.windowInsetsController?.let { controller ->
                    controller.systemBarsBehavior =
                        android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars())
                }
            }
        } catch (error: RuntimeException) {
            android.util.Log.e("IvanToyFullscreen", "CONFIG_RESTORE_FAILED", error)
        }
    }

    private fun closeFullscreenGameOverlay(view: View, restoreCard: Boolean) {
        unregisterFullscreenConfigCallback()
        if (restoreCard) fullscreenGameCard?.setFullscreenMode(false)
        val manager = fullscreenGameWindowManager
            ?: (view.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
        val removed = removeFullscreenOverlay(view, manager)

        if (!removed) {
            // Keep the reference so a later close/detach can retry removal. The fallback
            // above disables touch and visibility, so the stale window cannot cover chat.
            fullscreenGameCard?.dispose()
            ToyGameRuntime.close()
            gameAttachmentState.onFullscreenClosed()
            restoreFullscreenVisibility()
            android.util.Log.e("IvanToyFullscreen", "REMOVE_STILL_ATTACHED: overlay made invisible and non-touchable")
            return
        }

        if (fullscreenGameOverlay === view) {
            fullscreenGameOverlay = null
            fullscreenGameWindowManager = null
        }
        val disposeDetachedGame = gameAttachmentState.shouldDisposeOnFullscreenClose()
        if (restoreCard && !disposeDetachedGame) {
            restoreFullscreenGameCard(view.context)
        } else {
            clearFullscreenGameCardReferences()
        }
        if (disposeDetachedGame) {
            gameAttachmentState.onFullscreenClosed()
            ToyGameRuntime.close()
        }
        restoreFullscreenVisibility()
    }

    /**
     * Remove the full-screen application overlay without ever leaving a touchable
     * transparent window above the chat if WindowManager rejects the first removal.
     */
    private fun removeFullscreenOverlay(view: View, manager: WindowManager?): Boolean {
        if (!view.isAttachedToWindow) return true
        if (manager == null) {
            view.visibility = View.INVISIBLE
            return false
        }
        return try {
            manager.removeViewImmediate(view)
            !view.isAttachedToWindow
        } catch (error: RuntimeException) {
            android.util.Log.w("IvanToyFullscreen", "REMOVE_IMMEDIATE_FAILED", error)
            val params = view.layoutParams as? WindowManager.LayoutParams
            if (params != null) {
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                params.alpha = 0f
                view.visibility = View.INVISIBLE
                runCatching { manager.updateViewLayout(view, params) }
                    .onFailure { android.util.Log.w("IvanToyFullscreen", "DISABLE_STALE_OVERLAY_FAILED", it) }
            } else {
                view.visibility = View.INVISIBLE
            }
            runCatching { manager.removeView(view) }
                .onFailure { android.util.Log.w("IvanToyFullscreen", "REMOVE_FALLBACK_FAILED", it) }
            !view.isAttachedToWindow
        }
    }

    /**
     * Tear down the hosted game before publishing the empty runtime state.
     * The state collector also removes GAME cards when it sees null; removing
     * the card first makes that observer a harmless no-op instead of allowing
     * two teardown paths to race while RecyclerView is detaching the view.
     */
    private fun closeGameCard() {
        fullscreenGameOverlay?.let { overlay ->
            closeFullscreenGameOverlay(overlay, restoreCard = false)
        }
        removePluginCards(ChatMessageType.GAME)
        ToyGameRuntime.close()
    }

    private fun restoreFullscreenVisibility() {
        if (!fullscreenVisibilitySuppressed) return
        fullscreenVisibilitySuppressed = false
        runCatching { onFullscreenVisibilityChanged?.invoke(false) }
            .onFailure { android.util.Log.w("IvanToyFullscreen", "OVERLAY_RESTORE_FAILED", it) }
    }

    private fun restoreFullscreenGameCard(context: Context) {
        val card = fullscreenGameCard
        val parent = fullscreenGameOriginalParent
        val params = fullscreenGameOriginalParams
        val gameId = fullscreenGameId
        if (card != null && parent != null && params != null) {
            runCatching {
                (card.parent as? ViewGroup)?.removeView(card)
                val index = fullscreenGameOriginalIndex.coerceIn(0, parent.childCount)
                parent.addView(card, index, params)
                card.bind(gameId ?: "tetris", close = {
                    closeGameCard()
                }, fullscreen = false, onFullscreen = {
                    showToyFullscreen(context, gameId ?: "tetris", card)
                })
            }.onFailure { android.util.Log.e("IvanToyFullscreen", "RESTORE_CARD_FAILED", it) }
        }
        clearFullscreenGameCardReferences()
    }

    private fun clearFullscreenGameCardReferences() {
        fullscreenGameCard = null
        fullscreenGameOriginalParent = null
        fullscreenGameOriginalIndex = -1
        fullscreenGameOriginalParams = null
        fullscreenGameId = null
    }

    private fun bindTimersCard(holder: MessageViewHolder) {
        val context = holder.itemView.context
        val snapshots = TimerStateFlow.timers.value
        val active = snapshots.isNotEmpty()
        val localized = AppLanguage.wrap(context)
        holder.timerStatus?.text = if (!active) localized.getString(R.string.ui_timer_none_active) else localized.getString(R.string.ui_timer_active_count, snapshots.size)
        holder.timerControlsRow?.visibility = View.GONE
        holder.timerPause?.visibility = View.GONE
        holder.timerStop?.visibility = View.GONE
        holder.timerList?.removeAllViews()
        snapshots.forEach { timer ->
            val left = if (timer.isPaused) timer.remainingMillis else (timer.endAtEpochMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            val seconds = (left + 999L) / 1000L
            val row = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(context, 5), 0, dp(context, 5)) }
            row.addView(TextView(context).apply {
                text = localized.getString(R.string.ui_timer_row, timer.id, timer.label, seconds / 60, seconds % 60, if (timer.isPaused) localized.getString(R.string.ui_timer_paused_suffix) else "")
                textSize = 15f; setTextColor(0xFF17243A.toInt())
            })
            val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(Button(context).apply {
                text = if (timer.isPaused) localized.getString(R.string.ui_timer_resume) else localized.getString(R.string.ui_timer_pause); isAllCaps = false
                setOnClickListener { TimerEngine.execute(if (timer.isPaused) TimerCommand.Resume(timer.id) else TimerCommand.Pause(timer.id)); bindTimersCard(holder) }
            }, LinearLayout.LayoutParams(0, dp(context, 42), 1f))
            actions.addView(Button(context).apply {
                text = localized.getString(R.string.ui_timer_stop); isAllCaps = false
                setOnClickListener { TimerEngine.execute(TimerCommand.Stop(timer.id)); bindTimersCard(holder) }
            }, LinearLayout.LayoutParams(0, dp(context, 42), 1f).apply { marginStart = dp(context, 6) })
            row.addView(actions); holder.timerList?.addView(row)
        }

        val presetContainer = holder.timerPresets
        presetContainer?.removeAllViews()
        val pack = InstalledPluginStore(context).timerPackage()
        val enabled = pack != null && PluginPreferences(context).isEnabled(pack.id, true)
        if (!active && enabled && pack != null && pack.timerPresets.isNotEmpty()) {
            presetContainer?.visibility = View.VISIBLE
            presetContainer?.addView(TextView(context).apply {
                text = localized.getString(R.string.ui_timer_quick_start)
                textSize = 13f
                setTextColor(0xFF526174.toInt())
                setPadding(0, 0, 0, dp(context, 4))
            })
            pack.timerPresets.forEach { preset ->
                presetContainer?.addView(Button(context).apply {
                    text = localized.getString(R.string.plugin_timer_start_preset, preset.title)
                    isAllCaps = false
                    setOnClickListener {
                        TimerEngine.initialize(context)
                        val result = TimerEngine.execute(
                            TimerCommand.Start(preset.durationSeconds * 1000L, preset.title)
                        )
                        Toast.makeText(context, result, Toast.LENGTH_SHORT).show()
                    }
                }, LinearLayout.LayoutParams(-1, dp(context, 44)).apply {
                    topMargin = dp(context, 4)
                })
            }
        } else {
            presetContainer?.visibility = View.GONE
        }
    }

    private fun dp(context: android.content.Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun upsertGameCard(gameId: String) {
        if (!isPluginCardInstalled(ChatMessageType.GAME)) return
        val oldPositions = messages.indices.filter { messages[it].type == ChatMessageType.GAME }
        oldPositions.asReversed().forEach { index ->
            messages.removeAt(index)
            notifyItemRemoved(index)
        }
        messages.add(ChatMessage(gameId, ChatMessageType.GAME, false))
        notifyItemInserted(messages.lastIndex)
    }

    fun upsertTimersCard() {
        if (!isPluginCardInstalled(ChatMessageType.TIMERS)) {
            removePluginCards(ChatMessageType.TIMERS)
            return
        }
        val card = messages.firstOrNull { it.type == ChatMessageType.TIMERS } ?: ChatMessage("", ChatMessageType.TIMERS, false)
        messages.removeAll { it.type == ChatMessageType.TIMERS }
        messages.add(card)
        notifyDataSetChanged()
    }
    private fun isPluginCardInstalled(type: ChatMessageType): Boolean = when (type) {
        ChatMessageType.NOTES -> installedPlugins?.isInstalled(NotesPackage.PLUGIN_ID) == true
        ChatMessageType.RADIO -> installedPlugins?.isInstalled(RadioPlugin.PLUGIN_ID) == true
        ChatMessageType.TIMERS -> installedPlugins?.isInstalled(PluginPackage.TIMER_PLUGIN_ID) == true
        ChatMessageType.GAME -> installedPlugins?.isInstalled(ToysPlugin.PLUGIN_ID) == true && pluginPreferences?.isEnabled(ToysPlugin.PLUGIN_ID, true) == true
        else -> true
    }

    private fun removePluginCards(type: ChatMessageType, notify: Boolean = true) {
        val positions = messages.indices.filter { messages[it].type == type }
        if (positions.isEmpty()) return
        positions.asReversed().forEach { index ->
            messages.removeAt(index)
            if (notify) notifyItemRemoved(index)
        }
        if (type == ChatMessageType.NOTES) onNotesCardRemoved?.invoke()
    }

    private fun pruneUninstalledPluginCards(notify: Boolean = true) {
        val positions = messages.indices.filter { type ->
            val messageType = messages[type].type
            messageType in PLUGIN_CARD_TYPES && !isPluginCardInstalled(messageType)
        }
        if (positions.isEmpty()) return
        positions.asReversed().forEach { index ->
            messages.removeAt(index)
            if (notify) notifyItemRemoved(index)
        }
        onNotesCardRemoved?.invoke()
    }

    override fun onViewRecycled(holder: MessageViewHolder) {
        // A fullscreen game card is temporarily reparented outside RecyclerView.
        // Recycling its holder must not cancel the live fullscreen state collector.
        if (holder.toyGameCard !== fullscreenGameCard) holder.toyGameCard?.dispose()
        holder.notesTitle?.text = ""
        holder.notesCount?.text = ""
        holder.notesPreview?.text = ""
        super.onViewRecycled(holder)
    }

    private fun bindNotesCard(holder: MessageViewHolder) {
        val snapshot = NotesStateFlow.state.value
        if (!snapshot.installed) {
            holder.itemView.visibility = View.GONE
            holder.notesTitle?.text = ""
            holder.notesCount?.text = ""
            holder.notesPreview?.text = ""
            return
        }
        holder.itemView.visibility = View.VISIBLE
        val localized = AppLanguage.wrap(holder.itemView.context)
        holder.notesTitle?.text = localized.getString(R.string.plugin_notes_card_title)
        holder.notesCount?.text = localized.getString(R.string.plugin_notes_card_count, snapshot.count)
        holder.notesPreview?.text = snapshot.notes.take(5).joinToString("\n\n") { note ->
            "• " + note.text.take(240)
        }.ifBlank { localized.getString(R.string.plugin_notes_card_empty) }
        holder.notesOpen?.setDebouncedClickListener { onOpenNotes?.invoke() }
        holder.notesClose?.setDebouncedClickListener { closeNotesCard() }
    }

    fun closeNotesCard() {
        removePluginCards(ChatMessageType.NOTES)
    }

    fun upsertNotesCard() {
        if (!isPluginCardInstalled(ChatMessageType.NOTES)) return
        val card = messages.firstOrNull { it.type == ChatMessageType.NOTES }
            ?: ChatMessage("", ChatMessageType.NOTES, false)
        messages.removeAll { it.type == ChatMessageType.NOTES }
        messages.add(card)
        notifyDataSetChanged()
    }

    fun upsertRadioCard() {
        if (!isPluginCardInstalled(ChatMessageType.RADIO)) {
            removePluginCards(ChatMessageType.RADIO)
            return
        }
        val card = messages.firstOrNull { it.type == ChatMessageType.RADIO }
            ?: ChatMessage("", ChatMessageType.RADIO, false)
        messages.removeAll { it.type == ChatMessageType.RADIO }
        messages.add(card)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = messages.size

    fun addMessage(message: ChatMessage) {
        if (message.type in PLUGIN_CARD_TYPES && !isPluginCardInstalled(message.type)) return
        messages.add(message)
        notifyItemInserted(messages.lastIndex)
    }

    fun refreshLanguage() {
        pruneUninstalledPluginCards()
        notifyDataSetChanged()
    }

    fun setAvatarState(state: AvatarState) {
        if (avatarState == state) return
        avatarState = state
        if (itemCount > 0) notifyItemRangeChanged(0, itemCount)
    }

    class MessageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val messageText: TextView = itemView.findViewById(R.id.messageText)
        val imagePreview: ImageView? = itemView.findViewById(R.id.messageImage)
        val typeLabel: TextView? = itemView.findViewById(R.id.messageTypeLabel)
        val messageRow: LinearLayout? = itemView.findViewById(R.id.messageRow)
        val messageAvatar: CharacterAvatarView? = replaceAvatarPlaceholder(itemView)
        val repeatButton: Button? = itemView.findViewById(R.id.repeatMessageButton)
        val replaySpeechButton: Button? = itemView.findViewById(R.id.replaySpeechButton)
        val copyMessageButton: Button? = itemView.findViewById(R.id.copyMessageButton)
        val radioHeader: TextView? = itemView.findViewById(R.id.radioHeader)
        val radioStation: TextView? = itemView.findViewById(R.id.radioStationName)
        val radioStatus: TextView? = itemView.findViewById(R.id.radioStatus)
        val radioDetail: TextView? = itemView.findViewById(R.id.radioDetail)
        val radioVolumeLabel: TextView? = itemView.findViewById(R.id.radioVolumeLabel)
        val radioVolume: SeekBar? = itemView.findViewById(R.id.radioVolume)
        val radioPrevious: Button? = itemView.findViewById(R.id.radioPrevious)
        val radioPlayPause: Button? = itemView.findViewById(R.id.radioPlayPause)
        val radioStop: Button? = itemView.findViewById(R.id.radioStop)
        val radioNext: Button? = itemView.findViewById(R.id.radioNext)
        val radioOpen: Button? = itemView.findViewById(R.id.radioOpen)
        val radioFullscreen: Button? = itemView.findViewById(R.id.radioFullscreen)
        val radioClose: Button? = itemView.findViewById(R.id.radioClose)
        val notesTitle: TextView? = itemView.findViewById(R.id.notesCardTitle)
        val notesCount: TextView? = itemView.findViewById(R.id.notesCardCount)
        val notesPreview: TextView? = itemView.findViewById(R.id.notesCardPreview)
        val notesOpen: Button? = itemView.findViewById(R.id.notesCardOpen)
        val notesClose: Button? = itemView.findViewById(R.id.notesCardClose)
        val timerStatus: TextView? = itemView.findViewById(R.id.timerCardStatus)
        val timerPause: Button? = itemView.findViewById(R.id.timerPause)
        val timerStop: Button? = itemView.findViewById(R.id.timerStop)
        val timerPresets: LinearLayout? = itemView.findViewById(R.id.timerPresetContainer)
        val timerControlsRow: LinearLayout? = itemView.findViewById(R.id.timerControlsRow)
        val timerList: LinearLayout? = itemView.findViewById(R.id.timerListContainer)
        val toyGameCard: ToyGameCardView? = itemView.findViewById(R.id.toyGameCard)

        companion object {
            private fun replaceAvatarPlaceholder(itemView: View): CharacterAvatarView? {
                val placeholder = itemView.findViewById<View>(R.id.messageAvatar) ?: return null
                if (placeholder is CharacterAvatarView) return placeholder
                val parent = placeholder.parent as? ViewGroup ?: return null
                val index = parent.indexOfChild(placeholder)
                val params = placeholder.layoutParams.apply {
                    width = (42f * itemView.resources.displayMetrics.density).toInt()
                    height = (42f * itemView.resources.displayMetrics.density).toInt()
                }
                val avatar = CharacterAvatarView(itemView.context).apply {
                    id = R.id.messageAvatar
                    contentDescription = AppLanguage.wrap(itemView.context).getString(R.string.avatar_description)
                }
                parent.removeViewAt(index)
                parent.addView(avatar, index, params)
                return avatar
            }
        }
    }

    companion object {
        private val PLUGIN_CARD_TYPES = setOf(ChatMessageType.NOTES, ChatMessageType.RADIO, ChatMessageType.TIMERS, ChatMessageType.GAME)
        private const val VIEW_TYPE_TEXT = 0
        private const val VIEW_TYPE_IMAGE = 1
        private const val VIEW_TYPE_WEB = 2
        private const val VIEW_TYPE_RADIO = 3
        private const val VIEW_TYPE_NOTES = 4
        private const val VIEW_TYPE_TIMERS = 5
        private const val VIEW_TYPE_GAME = 6
    }
}


private fun sanitizeRadioError(value: String, streamLinkLabel: String): String =
    value.replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
        .replace(Regex("""https?://\S+"""), streamLinkLabel)
        .replace(Regex("""\s+"""), " ")
        .trim()
        .take(320)

private fun View.setDebouncedClickListener(intervalMs: Long = 220L, action: () -> Unit) {
    var lastClickAt = 0L
    setOnClickListener {
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastClickAt == 0L || now - lastClickAt >= intervalMs) {
            lastClickAt = now
            action()
        }
    }
}
