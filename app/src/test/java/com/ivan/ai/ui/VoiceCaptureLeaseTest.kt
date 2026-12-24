package com.ivan.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCaptureLeaseTest {
    @Test
    fun onlyOneControllerCanOwnMicrophoneAtATime() {
        VoiceCaptureLease.release("notes")
        VoiceCaptureLease.release("chat")
        assertTrue(VoiceCaptureLease.tryAcquire("notes"))
        assertFalse(VoiceCaptureLease.tryAcquire("chat"))
        assertEquals("notes", VoiceCaptureLease.currentOwnerForTest())
        VoiceCaptureLease.release("notes")
        assertTrue(VoiceCaptureLease.tryAcquire("chat"))
        VoiceCaptureLease.release("chat")
    }

    @Test
    fun releasingAnotherControllersLeaseDoesNotUnlockMicrophone() {
        VoiceCaptureLease.release("notes")
        assertTrue(VoiceCaptureLease.tryAcquire("notes"))
        VoiceCaptureLease.release("overlay")
        assertFalse(VoiceCaptureLease.tryAcquire("chat"))
        VoiceCaptureLease.release("notes")
    }

    @Test
    fun sameControllerCanReacquireItsLease() {
        VoiceCaptureLease.release("notes")
        assertTrue(VoiceCaptureLease.tryAcquire("notes"))
        assertTrue(VoiceCaptureLease.tryAcquire("notes"))
        VoiceCaptureLease.release("notes")
    }
}
