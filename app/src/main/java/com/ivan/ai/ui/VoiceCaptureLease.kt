package com.ivan.ai.ui

/**
 * Process-wide lease for the single physical microphone capture pipeline.
 * Chat, overlay and Notes each own a VoiceController; only one may start Vosk
 * AudioRecord at a time. Lease ownership is released by the owning controller.
 */
internal object VoiceCaptureLease {
    private val lock = Any()
    private var owner: String? = null

    fun tryAcquire(requester: String): Boolean = synchronized(lock) {
        val current = owner
        if (current == null || current == requester) {
            owner = requester
            true
        } else {
            false
        }
    }

    fun release(requester: String) = synchronized(lock) {
        if (owner == requester) owner = null
    }

    internal fun currentOwnerForTest(): String? = synchronized(lock) { owner }
}
