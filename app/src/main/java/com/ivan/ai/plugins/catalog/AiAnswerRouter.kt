package com.ivan.ai.plugins.catalog

import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

data class AiAnswerRequest(
    val grade: Int,
    val subject: String,
    val mode: String,
    val question: String,
    val prompt: String
)

enum class AiAnswerSource { ONLINE, LOCAL }
data class AiAnswerResult(val answer: String, val source: AiAnswerSource)

fun interface NetworkAvailability {
    fun hasInternet(): Boolean
}

interface OnlineAnswerProvider {
    fun isConfigured(): Boolean = true
    fun answer(request: AiAnswerRequest): String?
    fun cancel() = Unit
}

interface LocalAnswerProvider {
    fun answer(request: AiAnswerRequest): String?
    fun cancel() = Unit
}

/** Online-first routing with a hard online deadline and a silent local fallback. */
class AiAnswerRouter(
    private val network: NetworkAvailability,
    private val online: OnlineAnswerProvider,
    private val local: LocalAnswerProvider,
    private val timeoutMillis: Long = ONLINE_TIMEOUT_MS,
    private val isCancelled: () -> Boolean = { false },
    private val isUsable: (String) -> Boolean = { it.isNotBlank() },
    private val normalize: (String) -> String = StudyAnswerNormalizer::normalize
) {
    private val cancelled = AtomicBoolean(false)

    fun answer(request: AiAnswerRequest): AiAnswerResult {
        require(timeoutMillis > 0) { "Online timeout must be positive." }
        checkNotCancelled()
        val hasNetwork = runCatching { network.hasInternet() }.getOrDefault(false)
        if (hasNetwork && online.isConfigured()) {
            val executor = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "ivan-study-online").apply { isDaemon = true }
            }
            val future = executor.submit<String?> { online.answer(request) }
            try {
                val response = future.get(timeoutMillis, TimeUnit.MILLISECONDS)
                checkNotCancelled()
                if (!response.isNullOrBlank() && runCatching { isUsable(response) }.getOrDefault(false)) {
                    val cleaned = normalize(response)
                    if (cleaned.isNotBlank()) return AiAnswerResult(cleaned, AiAnswerSource.ONLINE)
                }
            } catch (_: TimeoutException) {
                future.cancel(true)
                online.cancel()
            } catch (_: CancellationException) {
                future.cancel(true)
                online.cancel()
                throw CancellationException("Study answer request cancelled.")
            } catch (_: InterruptedException) {
                future.cancel(true)
                online.cancel()
                Thread.currentThread().interrupt()
                throw CancellationException("Study answer request interrupted.")
            } catch (_: Exception) {
                future.cancel(true)
                online.cancel()
            } finally {
                executor.shutdownNow()
            }
        }
        checkNotCancelled()
        val localResponse = local.answer(request)
        checkNotCancelled()
        if (localResponse.isNullOrBlank()) {
            throw IllegalStateException("Local answer provider returned an empty answer.")
        }
        val cleaned = normalize(localResponse)
        if (cleaned.isBlank()) throw IllegalStateException("Local answer is empty after normalization.")
        return AiAnswerResult(cleaned, AiAnswerSource.LOCAL)
    }

    fun cancel() {
        cancelled.set(true)
        runCatching { online.cancel() }
        runCatching { local.cancel() }
    }

    private fun checkNotCancelled() {
        if (cancelled.get() || isCancelled()) {
            throw CancellationException("Study answer request cancelled.")
        }
    }

    companion object {
        const val ONLINE_TIMEOUT_MS = 6_000L
    }
}
