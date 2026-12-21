package com.ivan.ai.ui

import android.view.Gravity
import android.net.Uri
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import androidx.recyclerview.widget.RecyclerView
import com.ivan.ai.AppLanguage
import com.ivan.ai.R
import com.ivan.ai.model.AvatarState
import com.ivan.ai.model.ChatMessage
import com.ivan.ai.model.ChatMessageType
import com.ivan.ai.llm.AssistantPhase
import com.ivan.ai.llm.AssistantSiteActivity
import com.ivan.ai.text.LinkTextParser

class ChatAdapter(
    private val messages: MutableList<ChatMessage> = mutableListOf(),
    private val onLinkClick: ((String) -> Unit)? = null,
    private val onRepeatMessage: ((String) -> Unit)? = null,
    private val onReplaySpeech: ((String) -> Unit)? = null
) : RecyclerView.Adapter<ChatAdapter.MessageViewHolder>() {

    private var avatarState: AvatarState = AvatarState.IDLE
    private var assistantPhase: AssistantPhase = AssistantPhase.IDLE
    private var assistantSiteActivities: List<AssistantSiteActivity> = emptyList()

    override fun getItemViewType(position: Int): Int {
        return when (messages[position].type) {
            ChatMessageType.TEXT -> VIEW_TYPE_TEXT
            ChatMessageType.IMAGE -> VIEW_TYPE_IMAGE
            ChatMessageType.WEB -> VIEW_TYPE_WEB
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MessageViewHolder {
        val layoutId = when (viewType) {
            VIEW_TYPE_IMAGE -> R.layout.item_chat_image
            VIEW_TYPE_WEB -> R.layout.item_chat_web
            else -> R.layout.item_chat_text
        }
        val view = LayoutInflater.from(AppLanguage.wrap(parent.context)).inflate(layoutId, parent, false)
        return MessageViewHolder(view)
    }

    override fun onBindViewHolder(holder: MessageViewHolder, position: Int) {
        val message = messages[position]
        val localized = AppLanguage.wrap(holder.itemView.context)
        val parsedText = LinkTextParser.parse(message.content)
        val isLatestUserMessage = message.isFromUser &&
            position == messages.indexOfLast { it.isFromUser }
        val showAssistantPhase = isLatestUserMessage && assistantPhase != AssistantPhase.IDLE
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
        if (showAssistantPhase) {
            if (displayText.isNotEmpty()) displayText.append("\n\n")
            val statusStart = displayText.length
            displayText.append(assistantPhase.icon)
                .append(" ")
                .append(localized.getString(assistantPhase.labelRes))
            displayText.setSpan(
                StyleSpan(Typeface.BOLD),
                statusStart,
                displayText.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            displayText.setSpan(
                RelativeSizeSpan(0.9f),
                statusStart,
                displayText.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        holder.typeLabel?.text = when (message.type) {
            ChatMessageType.TEXT -> ""
            ChatMessageType.IMAGE -> localized.getString(R.string.image_message_label)
            ChatMessageType.WEB -> localized.getString(R.string.web_message_label)
        }
        holder.imagePreview?.apply {
            if (message.type == ChatMessageType.IMAGE) {
                visibility = View.VISIBLE
                setImageURI(Uri.parse(message.content))
            } else {
                setImageDrawable(null)
                visibility = View.GONE
            }
        }
        holder.messageText.visibility = if (
            message.type == ChatMessageType.IMAGE && !showAssistantPhase
        ) View.GONE else View.VISIBLE
        holder.messageText.text = displayText
        holder.siteActivityContainer?.apply {
            removeAllViews()
            val showActivities = isLatestUserMessage && assistantSiteActivities.isNotEmpty()
            visibility = if (showActivities) View.VISIBLE else View.GONE
            if (showActivities) assistantSiteActivities.forEach { activity ->
                addView(createSiteActivityRow(context, activity))
            }
        }
        holder.messageText.setTextIsSelectable(true)
        holder.repeatButton?.apply {
            text = localized.getString(R.string.chat_repeat)
            visibility = if (message.isFromUser && message.type == ChatMessageType.TEXT && onRepeatMessage != null) View.VISIBLE else View.GONE
            setOnClickListener { onRepeatMessage?.invoke(message.content) }
        }
        holder.replaySpeechButton?.apply {
            text = localized.getString(R.string.chat_listen)
            visibility = if (!message.isFromUser && onReplaySpeech != null) View.VISIBLE else View.GONE
            setOnClickListener { onReplaySpeech?.invoke(message.content) }
        }
        holder.messageText.movementMethod =
            if (onLinkClick != null && parsedText.links.isNotEmpty()) {
                LinkMovementMethod.getInstance()
            } else {
                null
            }
        holder.messageText.linksClickable = onLinkClick != null && parsedText.links.isNotEmpty()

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

    override fun getItemCount(): Int = messages.size

    fun addMessage(message: ChatMessage) {
        messages.add(message)
        notifyItemInserted(messages.lastIndex)
    }

    fun refreshLanguage() {
        notifyDataSetChanged()
    }

    fun setAvatarState(state: AvatarState) {
        if (avatarState == state) return
        avatarState = state
        if (itemCount > 0) notifyItemRangeChanged(0, itemCount)
    }

    fun setAssistantPhase(phase: AssistantPhase) {
        if (assistantPhase == phase) return
        assistantPhase = phase
        val latestUserIndex = messages.indexOfLast { it.isFromUser }
        if (latestUserIndex >= 0) notifyItemChanged(latestUserIndex)
    }

    fun setAssistantSiteActivities(activities: List<AssistantSiteActivity>) {
        if (assistantSiteActivities == activities) return
        assistantSiteActivities = activities
        val latestUserIndex = messages.indexOfLast { it.isFromUser }
        if (latestUserIndex >= 0) notifyItemChanged(latestUserIndex)
    }

    private fun createSiteActivityRow(context: android.content.Context, activity: AssistantSiteActivity): View {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val host = runCatching { android.net.Uri.parse(activity.url).host.orEmpty() }.getOrDefault("")
        if (host.isBlank()) {
            row.addView(TextView(context).apply {
                text = "🔎"
                textSize = 20f
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(32), dp(32)))
        } else {
            val icon = ImageView(context).apply {
                setImageResource(android.R.drawable.ic_menu_search)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = host
                tag = host
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(32), dp(32)))
            loadFavicon(host, icon)
        }
        val textColumn = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(context).apply {
            text = activity.title.ifBlank { host }
            textSize = 12f
            setTextColor(context.getColor(R.color.text_primary))
            maxLines = 2
        }
        val status = TextView(context).apply {
            val label = context.getString(activity.stage.labelRes)
            text = if (activity.detail.isBlank()) label else "$label · ${activity.detail.take(180)}"
            textSize = 10f
            setTextColor(context.getColor(R.color.blue_700))
            maxLines = 2
        }
        textColumn.addView(title)
        textColumn.addView(status)
        row.addView(textColumn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(8)
        })
        if (host.isNotBlank() && onLinkClick != null) {
            row.isClickable = true
            row.setOnClickListener { onLinkClick.invoke(activity.url) }
        }
        return row
    }

    private fun loadFavicon(host: String, image: ImageView) {
        val cached = faviconCache[host]
        if (cached != null) {
            image.setImageBitmap(cached)
            return
        }
        faviconExecutor.execute {
            var bitmap: Bitmap? = null
            val urls = listOf(
                "https://icons.duckduckgo.com/ip3/$host.ico",
                "https://www.google.com/s2/favicons?domain=$host&sz=64"
            )
            for (faviconUrl in urls) {
                try {
                    val connection = (URL(faviconUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 2_500
                        readTimeout = 2_500
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "IvanAI-Android/1.0")
                    }
                    try {
                        if (connection.responseCode in 200..299) {
                            bitmap = connection.inputStream.use { BitmapFactory.decodeStream(it) }
                        }
                    } finally {
                        connection.disconnect()
                    }
                    if (bitmap != null) break
                } catch (_: Exception) {
                    // Try the alternate favicon source; the row keeps its neutral fallback icon.
                }
            }
            val loadedBitmap = bitmap
            if (loadedBitmap != null) faviconCache[host] = loadedBitmap
            mainHandler.post {
                if (image.tag == host && loadedBitmap != null) image.setImageBitmap(loadedBitmap)
            }
        }
    }

    class MessageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val messageText: TextView = itemView.findViewById(R.id.messageText)
        val siteActivityContainer: LinearLayout? = itemView.findViewById(R.id.assistantActivityContainer)
        val imagePreview: ImageView? = itemView.findViewById(R.id.messageImage)
        val typeLabel: TextView? = itemView.findViewById(R.id.messageTypeLabel)
        val messageRow: LinearLayout? = itemView.findViewById(R.id.messageRow)
        val messageAvatar: CharacterAvatarView? = replaceAvatarPlaceholder(itemView)
        val repeatButton: Button? = itemView.findViewById(R.id.repeatMessageButton)
        val replaySpeechButton: Button? = itemView.findViewById(R.id.replaySpeechButton)

        companion object {
            private fun replaceAvatarPlaceholder(itemView: View): CharacterAvatarView? {
                val placeholder = itemView.findViewById<View>(R.id.messageAvatar) ?: return null
                if (placeholder is CharacterAvatarView) return placeholder
                val parent = placeholder.parent as? ViewGroup ?: return null
                val index = parent.indexOfChild(placeholder)
                val params = placeholder.layoutParams.apply {
                    width = (48f * itemView.resources.displayMetrics.density).toInt()
                    height = (48f * itemView.resources.displayMetrics.density).toInt()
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
        private val faviconExecutor = Executors.newFixedThreadPool(2)
        private val faviconCache = ConcurrentHashMap<String, Bitmap>()
        private val mainHandler = Handler(Looper.getMainLooper())
        private const val VIEW_TYPE_TEXT = 0
        private const val VIEW_TYPE_IMAGE = 1
        private const val VIEW_TYPE_WEB = 2
    }
}
