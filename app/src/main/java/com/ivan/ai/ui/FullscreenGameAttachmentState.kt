package com.ivan.ai.ui

/**
 * Tracks whether a fullscreen game still belongs to a live chat RecyclerView.
 * A game may outlive a temporary detach only while its fullscreen host is visible.
 */
internal class FullscreenGameAttachmentState {
    var recyclerAttached: Boolean = false
        private set

    private var disposeWhenFullscreenCloses = false

    fun onRecyclerAttached() {
        recyclerAttached = true
        disposeWhenFullscreenCloses = false
    }

    /** Returns true when the game should be disposed immediately. */
    fun onRecyclerDetached(fullscreenHostActive: Boolean): Boolean {
        recyclerAttached = false
        disposeWhenFullscreenCloses = fullscreenHostActive
        return !fullscreenHostActive
    }

    fun shouldDisposeOnFullscreenClose(): Boolean =
        disposeWhenFullscreenCloses || !recyclerAttached

    fun onFullscreenClosed() {
        disposeWhenFullscreenCloses = false
    }
}
