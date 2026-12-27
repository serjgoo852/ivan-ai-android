package com.ivan.ai.llm

import com.ivan.ai.R

enum class AssistantSiteStage(val labelRes: Int) {
    SEARCHING(R.string.assistant_site_searching),
    FOUND(R.string.assistant_site_found),
    OPENING(R.string.assistant_site_opening),
    READING(R.string.assistant_site_reading),
    READ(R.string.assistant_site_read),
    FAILED(R.string.assistant_site_failed)
}

data class AssistantSiteActivity(
    val title: String,
    val url: String = "",
    val stage: AssistantSiteStage,
    val detail: String = ""
)


enum class AssistantResourceStage(val labelRes: Int) {
    ATTACHED(R.string.assistant_resource_attached),
    READING(R.string.assistant_resource_reading),
    READ(R.string.assistant_resource_read),
    PREPARING(R.string.assistant_resource_preparing),
    READY(R.string.assistant_resource_ready),
    FAILED(R.string.assistant_resource_failed)
}

data class AssistantResourceActivity(
    val title: String,
    val uri: String = "",
    val mimeType: String = "",
    val stage: AssistantResourceStage,
    val detail: String = ""
)

enum class AssistantGigaChatStage(val icon: String, val labelRes: Int) {
    CONNECTING("☁️", R.string.assistant_gigachat_connecting),
    AUTHORIZING("🔐", R.string.assistant_gigachat_authorizing),
    AUTHENTICATING("🔑", R.string.assistant_gigachat_authenticating),
    SENDING("📤", R.string.assistant_gigachat_sending),
    READING("📥", R.string.assistant_gigachat_reading),
    RECEIVED("✓", R.string.assistant_gigachat_received),
    FAILED("⚠️", R.string.assistant_gigachat_failed),
    CANCELLED("⏹", R.string.assistant_gigachat_cancelled),
    FALLBACK("↩", R.string.assistant_gigachat_fallback)
}

data class AssistantGigaChatActivity(
    val stage: AssistantGigaChatStage,
    val detail: String = ""
)

data class AssistantActivityEvent(
    val phase: AssistantPhase? = null,
    val site: AssistantSiteActivity? = null,
    val resource: AssistantResourceActivity? = null,
    val gigaChat: AssistantGigaChatActivity? = null
)
