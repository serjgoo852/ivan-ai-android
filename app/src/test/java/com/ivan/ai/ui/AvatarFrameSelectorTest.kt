package com.ivan.ai.ui

import com.ivan.ai.model.AvatarState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AvatarFrameSelectorTest {
    @Test fun idleUsesPortraitWithoutAtlasPose() {
        assertNull(AvatarFrameSelector.frameIndexFor(AvatarState.IDLE))
    }

    @Test fun eachActiveStateUsesOneStableCompletePose() {
        assertEquals(0, AvatarFrameSelector.frameIndexFor(AvatarState.LISTENING))
        assertEquals(3, AvatarFrameSelector.frameIndexFor(AvatarState.THINKING))
        assertEquals(6, AvatarFrameSelector.frameIndexFor(AvatarState.SPEAKING))
    }
}
