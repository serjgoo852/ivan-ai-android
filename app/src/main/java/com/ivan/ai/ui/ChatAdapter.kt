package com.ivan.ai.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.Spannable
import android.text.method.LinkMovementMethod
import android.text.style.URLSpan
import android.text.util.Linkify
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.ivan.ai.R
import com.ivan.ai.model.AvatarState
import com.ivan.ai.model.ChatMessage
import com.ivan.ai.model.ChatMessageType

class ChatAdapter(
    private val messages: MutableList<ChatMessage> = mutableListOf(),
    private val onReplay: (String) -> Unit = {}
) : RecyclerView.Adapter<ChatAdapter.MessageViewHolder>() {

    private var avatarState: AvatarState = AvatarState.IDLE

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
        val view = LayoutInflater.from(parent.context).inflate(layoutId, parent, false)
        return MessageViewHolder(view)
    }

    override fun onBindViewHolder(holder: MessageViewHolder, position: Int) {
        val message = messages[position]
        holder.messageText.text = message.content
        // Overlay views use a Service context, not an Activity context. URLSpan's
        // default ACTION_VIEW omits NEW_TASK and can crash the whole overlay process.
        // Keep only HTTP(S) links and launch the browser as a separate task safely.
        Linkify.addLinks(holder.messageText, Linkify.WEB_URLS)
        replaceWithSafeBrowserSpans(holder.messageText)
        holder.messageText.movementMethod = LinkMovementMethod.getInstance()
        holder.messageText.linksClickable = true
        holder.replayButton?.apply {
            visibility = if (!message.isFromUser && message.type == ChatMessageType.TEXT) View.VISIBLE else View.GONE
            contentDescription = "Повторить или продолжить озвучку"
            setOnClickListener { onReplay(message.content) }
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
                holder.itemView.context.getString(R.string.avatar_description)
        }
    }

    private fun replaceWithSafeBrowserSpans(textView: TextView) {
        val text = textView.text as? Spannable ?: return
        val spans = text.getSpans(0, text.length, URLSpan::class.java)
        spans.forEach { span ->
            val start = text.getSpanStart(span)
            val end = text.getSpanEnd(span)
            val flags = text.getSpanFlags(span)
            val url = span.url
            text.removeSpan(span)
            if (start >= 0 && end > start) {
                text.setSpan(SafeBrowserUrlSpan(url), start, end, flags)
            }
        }
    }

    private class SafeBrowserUrlSpan(url: String) : URLSpan(url) {
        override fun onClick(widget: View) {
            val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return
            if (uri.scheme?.lowercase() !in setOf("http", "https")) return
            val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                widget.context.startActivity(intent)
            } catch (error: ActivityNotFoundException) {
                Log.w(TAG, "No browser can open chat URL", error)
            } catch (error: SecurityException) {
                Log.w(TAG, "Browser launch was denied for chat URL", error)
            } catch (error: RuntimeException) {
                // A failed external hand-off must never terminate the overlay service.
                Log.e(TAG, "External URL launch failed", error)
            }
        }
    }

    override fun getItemCount(): Int = messages.size

    fun addMessage(message: ChatMessage) {
        messages.add(message)
        notifyItemInserted(messages.lastIndex)
    }

    fun setAvatarState(state: AvatarState) {
        if (avatarState == state) return
        avatarState = state
        if (itemCount > 0) notifyItemRangeChanged(0, itemCount)
    }

    class MessageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val messageText: TextView = itemView.findViewById(R.id.messageText)
        val replayButton: Button? = itemView.findViewById(R.id.replayButton)
        val messageRow: LinearLayout? = itemView.findViewById(R.id.messageRow)
        val messageAvatar: CharacterAvatarView? = replaceAvatarPlaceholder(itemView)

        companion object {
            private fun replaceAvatarPlaceholder(itemView: View): CharacterAvatarView? {
                val placeholder = itemView.findViewById<View>(R.id.messageAvatar) ?: return null
                if (placeholder is CharacterAvatarView) return placeholder
                val parent = placeholder.parent as? ViewGroup ?: return null
                val index = parent.indexOfChild(placeholder)
                val params = placeholder.layoutParams
                val avatar = CharacterAvatarView(itemView.context).apply {
                    id = R.id.messageAvatar
                    contentDescription = itemView.context.getString(R.string.avatar_description)
                }
                parent.removeViewAt(index)
                parent.addView(avatar, index, params)
                return avatar
            }
        }
    }

    companion object {
        private const val TAG = "IvanAI.Links"
        private const val VIEW_TYPE_TEXT = 0
        private const val VIEW_TYPE_IMAGE = 1
        private const val VIEW_TYPE_WEB = 2
    }
}
