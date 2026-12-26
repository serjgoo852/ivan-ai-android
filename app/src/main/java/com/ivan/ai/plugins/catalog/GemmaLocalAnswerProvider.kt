package com.ivan.ai.plugins.catalog

import android.content.Context
import com.ivan.ai.llm.AssistantPhase
import com.ivan.ai.llm.GemmaModelStore
import com.ivan.ai.llm.GemmaProvider
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Adapter around the existing on-device Gemma/LiteRT generation path. */
class GemmaLocalAnswerProvider(
    context: Context,
    private val modelFile: File,
    private val isCancelled: () -> Boolean = { false },
    private val onPhaseChanged: (AssistantPhase) -> Unit = {}
) : LocalAnswerProvider {
    private val appContext = context.applicationContext
    @Volatile private var cancelled = false

    override fun answer(request: AiAnswerRequest): String? {
        if (!GemmaModelStore.isValid(modelFile)) {
            throw IllegalStateException("Локальная модель не найдена или не прошла проверку.")
        }
        var result = generate(request.prompt)
        if (request.mode == StudyAssistantQa.SIMPLE &&
            !StudyAssistantQa.simpleAnswerUsable(result.first, request.question)
        ) {
            result = generate(
                StudyAssistantQa.simpleRetryPrompt(request.grade, request.subject, request.question)
            )
        }
        return result.first?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException(result.second ?: "Локальная модель не вернула ответ.")
    }

    private fun generate(prompt: String): Pair<String?, String?> {
        checkNotCancelled()
        val latch = CountDownLatch(1)
        var answer: String? = null
        var error: String? = null
        GemmaProvider.generate(
            context = appContext,
            modelFile = modelFile,
            prompt = prompt,
            onlineSearchEnabled = false,
            onPhaseChanged = { phase -> if (!cancelled && !isCancelled()) onPhaseChanged(phase) },
            onComplete = { text, failure ->
                answer = text
                error = failure
                latch.countDown()
            }
        )
        while (!latch.await(200, TimeUnit.MILLISECONDS)) checkNotCancelled()
        checkNotCancelled()
        return answer to error
    }

    override fun cancel() {
        cancelled = true
        GemmaProvider.cancelGeneration()
    }

    private fun checkNotCancelled() {
        if (cancelled || isCancelled()) throw CancellationException("Study answer request cancelled.")
    }
}
