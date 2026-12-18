package com.ivan.ai.ui

import com.ivan.ai.model.AvatarState

/**
 * Selects one complete pose for each state. Atlas frames are not animated as
 * a timed sequence because that creates visible whole-body pose switching.
 */
internal object AvatarFrameSelector {
    fun frameIndexFor(state: AvatarState): Int? = when (state) {
        AvatarState.IDLE -> null
        AvatarState.LISTENING -> 0
        AvatarState.THINKING -> 3
        AvatarState.SPEAKING -> 6
    }
}
