package com.ivan.ai.plugins.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AiAnswerRouterTest {
    private val request = AiAnswerRequest(
        grade = 8,
        subject = "Алгебра",
        mode = StudyAssistantQa.STEPS,
        question = "x² - 5x + 6 = 0",
        prompt = "реши квадратное уравнение"
    )

    @Test fun validatedNetworkAndHttp200UseOnlineProvider() {
        val localCalls = AtomicInteger()
        val online = FakeOnline { "Онлайн ответ" }
        val result = AiAnswerRouter(
            network = NetworkAvailability { true },
            online = online,
            local = LocalAnswerProvider { localCalls.incrementAndGet(); "Офлайн ответ" }
        ).answer(request)
        assertEquals(AiAnswerSource.ONLINE, result.source)
        assertEquals("Онлайн ответ", result.answer)
        assertEquals(1, online.calls.get())
        assertEquals(0, localCalls.get())
    }

    @Test fun noNetworkSkipsOnlineAndUsesLocalProvider() {
        val online = FakeOnline { "Онлайн ответ" }
        val result = AiAnswerRouter(
            network = NetworkAvailability { false },
            online = online,
            local = LocalAnswerProvider { "Офлайн ответ" }
        ).answer(request)
        assertEquals(AiAnswerSource.LOCAL, result.source)
        assertEquals(0, online.calls.get())
    }

    @Test fun httpFailureFallsBackSilently() {
        val result = AiAnswerRouter(
            network = NetworkAvailability { true },
            online = FakeOnline { throw IllegalStateException("HTTP 503") },
            local = LocalAnswerProvider { "Локальный ответ" }
        ).answer(request)
        assertEquals(AiAnswerSource.LOCAL, result.source)
    }

    @Test fun onlineTimeoutFallsBackWithinConfiguredDeadline() {
        val result = AiAnswerRouter(
            network = NetworkAvailability { true },
            online = FakeOnline {
                Thread.sleep(5_000)
                "слишком поздно"
            },
            local = LocalAnswerProvider { "Локальный ответ" },
            timeoutMillis = 40
        ).answer(request)
        assertEquals(AiAnswerSource.LOCAL, result.source)
    }

    @Test fun onlineAndLocalAnswersUseTheSameFormulaSanitizer() {
        val raw = "x \\\\neq 2, ax^2 + b^2 = 0, x_1 = 1, x_2 = 2, √(D)"
        val expected = "x ≠ 2, ax² + b² = 0, x₁ = 1, x₂ = 2, √D"
        val online = AiAnswerRouter(
            NetworkAvailability { true },
            FakeOnline { raw },
            LocalAnswerProvider { "unused" }
        ).answer(request)
        val local = AiAnswerRouter(
            NetworkAvailability { false },
            FakeOnline { raw },
            LocalAnswerProvider { raw }
        ).answer(request)
        assertEquals(expected, online.answer)
        assertEquals(expected, local.answer)
    }

    @Test fun blankOrRejectedOnlineAnswerFallsBackLocally() {
        val result = AiAnswerRouter(
            network = NetworkAvailability { true },
            online = FakeOnline { "эхо" },
            local = LocalAnswerProvider { "локальный ответ" },
            isUsable = { it != "эхо" }
        ).answer(request)
        assertEquals(AiAnswerSource.LOCAL, result.source)
    }

    @Test fun cancellationDoesNotStartLocalFallback() {
        val localCalls = AtomicInteger()
        val router = AiAnswerRouter(
            network = NetworkAvailability { true },
            online = FakeOnline { "ok" },
            local = LocalAnswerProvider { localCalls.incrementAndGet(); "локально" },
            isCancelled = { true }
        )
        try {
            router.answer(request)
            throw AssertionError("Expected cancellation")
        } catch (_: java.util.concurrent.CancellationException) {
            assertEquals(0, localCalls.get())
        }
    }

    private class FakeOnline(private val response: () -> String?) : OnlineAnswerProvider {
        val calls = AtomicInteger()
        override fun answer(request: AiAnswerRequest): String? {
            calls.incrementAndGet()
            return response()
        }
    }
}
