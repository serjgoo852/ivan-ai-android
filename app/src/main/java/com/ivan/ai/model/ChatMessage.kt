package com.ivan.ai.model

data class ChatMessage(
    val content: String,
    val type: ChatMessageType = ChatMessageType.TEXT,
    val isFromUser: Boolean = false
)

enum class ChatMessageType {
    TEXT,
    IMAGE,
    WEB,
    RADIO,
    NOTES,
    TIMERS,
    GAME
}
