package com.ivan.ai.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullscreenGameAttachmentStateTest {
    @Test
    fun collapsingChatWithoutFullscreenGameDisposesImmediately() {
        val state = FullscreenGameAttachmentState()
        state.onRecyclerAttached()

        assertTrue(state.onRecyclerDetached(fullscreenHostActive = false))
        assertTrue(state.shouldDisposeOnFullscreenClose())
    }

    @Test
    fun collapsingChatDuringFullscreenDefersDisposalUntilFullscreenCloses() {
        val state = FullscreenGameAttachmentState()
        state.onRecyclerAttached()

        assertFalse(state.onRecyclerDetached(fullscreenHostActive = true))
        assertTrue(state.shouldDisposeOnFullscreenClose())

        state.onFullscreenClosed()
        assertTrue(state.shouldDisposeOnFullscreenClose())
    }

    @Test
    fun reattachingChatBeforeFullscreenClosesKeepsTheLiveGame() {
        val state = FullscreenGameAttachmentState()
        state.onRecyclerAttached()
        state.onRecyclerDetached(fullscreenHostActive = true)

        state.onRecyclerAttached()

        assertFalse(state.shouldDisposeOnFullscreenClose())
    }
}
