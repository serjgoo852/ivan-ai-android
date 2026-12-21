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
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.ivan.ai.AppLanguage
import com.ivan.ai.R
import com.ivan.ai.model.AvatarState
import com.ivan.ai.model.ChatMessage
import com.ivan.ai.model.ChatMessageType
import com.ivan.ai.llm.AssistantPhase
import com.ivan.ai.text.LinkTextParser

class ChatAdapter(
    private val messages: MutableList<ChatMessage> = mutableListOf(),
    private val onLinkClick: ((String) -> Unit)? = null,
    private val onRepeatMessage: ((String) -> Unit)? = null,
    private val onReplaySpeech: ((String) -> Unit)? = null
) : RecyclerView.Adapter<ChatAdapter.MessageViewHolder>() {

    private var avatarState: AvatarState = AvatarState.IDLE
    private var assistantPhase: AssistantPhase = AssistantPhase.IDLE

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

    class MessageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val messageText: TextView = itemView.findViewById(R.id.messageText)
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
        private const val VIEW_TYPE_TEXT = 0
        private const val VIEW_TYPE_IMAGE = 1
        private const val VIEW_TYPE_WEB = 2
    }
}
