package com.ivan.ai.plugins.radio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioAudioFileValidatorTest {
    @Test fun acceptsAudioMimeType() {
        assertTrue(RadioAudioFileValidator.isSupported("audio/mpeg", byteArrayOf(0xFF.toByte(), 0xFB.toByte())))
    }

    @Test fun acceptsMp3SignatureWhenServerUsesGenericBinaryMime() {
        assertTrue(RadioAudioFileValidator.isSupported("application/octet-stream", "ID3".toByteArray()))
    }

    @Test fun acceptsOggAndFlacSignaturesForGenericBinaryMime() {
        assertTrue(RadioAudioFileValidator.isSupported("application/octet-stream", "OggS".toByteArray()))
        assertTrue(RadioAudioFileValidator.isSupported("application/octet-stream", "fLaC".toByteArray()))
    }

    @Test fun acceptsWaveSignatureForGenericBinaryMime() {
        assertTrue(RadioAudioFileValidator.isSupported(
            "application/octet-stream",
            "RIFF0000WAVE".toByteArray()
        ))
    }

    @Test fun rejectsHtmlEvenWhenServerClaimsAudioMime() {
        assertFalse(RadioAudioFileValidator.isSupported("audio/mpeg", "<html>error</html>".toByteArray()))
    }

    @Test fun rejectsHtmlWithGenericBinaryMime() {
        assertFalse(RadioAudioFileValidator.isSupported("application/octet-stream", "<html>error</html>".toByteArray()))
    }

    @Test fun rejectsUnknownBinaryAndVideoMime() {
        assertFalse(RadioAudioFileValidator.isSupported("application/octet-stream", byteArrayOf(1, 2, 3, 4)))
        assertFalse(RadioAudioFileValidator.isSupported("video/mp4", "ftypisom".toByteArray()))
    }

    @Test fun rejectsEmptyResponsePrefix() {
        assertFalse(RadioAudioFileValidator.isSupported("audio/mpeg", byteArrayOf()))
    }
}
