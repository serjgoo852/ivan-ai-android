package com.ivan.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class AssistantActivityEventTest {
    @Test
    fun gigaChatStagesAreRepresentedAsTimelineEvents() {
        val stages = listOf(
            AssistantGigaChatStage.CONNECTING,
            AssistantGigaChatStage.AUTHORIZING,
            AssistantGigaChatStage.AUTHENTICATING,
            AssistantGigaChatStage.SENDING,
            AssistantGigaChatStage.READING,
            AssistantGigaChatStage.RECEIVED
        )

        val events = stages.map { stage ->
            AssistantActivityEvent(gigaChat = AssistantGigaChatActivity(stage))
        }

        assertEquals(stages, events.mapNotNull { it.gigaChat?.stage })
        events.forEach { event ->
            assertNotNull(event.gigaChat)
            assertEquals(null, event.phase)
            assertEquals(null, event.site)
            assertEquals(null, event.resource)
        }
    }

    @Test
    fun failureCancellationAndFallbackKeepDiagnosticDetail() {
        val detail = "HTTP 503"
        val events = listOf(
            AssistantGigaChatStage.FAILED,
            AssistantGigaChatStage.CANCELLED,
            AssistantGigaChatStage.FALLBACK
        ).map { stage ->
            AssistantActivityEvent(gigaChat = AssistantGigaChatActivity(stage, detail))
        }

        assertEquals(3, events.size)
        events.forEach { event ->
            assertEquals(detail, event.gigaChat?.detail)
        }
    }
}
