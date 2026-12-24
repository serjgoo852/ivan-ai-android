package com.ivan.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class VoskTranscriptAccumulatorTest {
    @Test
    fun replacesCumulativeHypothesisInsteadOfAppendingDuplicateText() {
        val transcript = VoskTranscriptAccumulator()
        assertEquals("закрой", transcript.append("закрой"))
        assertEquals("закрой заметки", transcript.append("закрой заметки"))
        assertEquals("закрой заметки", transcript.append("закрой заметки"))
        assertEquals("закрой заметки", transcript.snapshot())
    }

    @Test
    fun joinsIndependentSegmentsAndRemovesTheirOverlap() {
        val transcript = VoskTranscriptAccumulator()
        transcript.append("открой")
        assertEquals("открой заметки", transcript.append("заметки"))
        assertEquals("открой заметки пожалуйста", transcript.append("заметки пожалуйста"))
    }

    @Test
    fun clearsTranscriptBetweenRecordingSessions() {
        val transcript = VoskTranscriptAccumulator()
        transcript.append("закрой заметки")
        transcript.clear()
        assertEquals("", transcript.snapshot())
        assertEquals("открой заметки", transcript.append("открой заметки"))
    }
}
