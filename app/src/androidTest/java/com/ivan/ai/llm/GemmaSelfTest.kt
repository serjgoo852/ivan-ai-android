package com.ivan.ai.llm

import android.app.Instrumentation
import android.util.Log
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Device-only, opt-in Gemma quality/performance smoke suite.
 *
 * It uses a synthetic memory snapshot and never reads or writes LocalMemoryStore.
 * Run with: ./gradlew :app:connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class GemmaSelfTest {
    private data class Case(
        val id: String,
        val prompt: String,
        val expectedHints: List<String> = emptyList()
    )

    @Test
    fun runMemoryContextAndLatencySuite() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val modelFile = GemmaModelStore.modelFile(context)
        assertTrue("Gemma model file is missing: ${modelFile.absolutePath}", modelFile.isFile)

        val initLatch = CountDownLatch(1)
        var initError: String? = null
        GemmaProvider.initialize(context, modelFile) { ready, error ->
            if (!ready) initError = error ?: "initialization failed"
            initLatch.countDown()
        }
        assertTrue("Gemma initialization timed out", initLatch.await(180, TimeUnit.SECONDS))
        assertTrue("Gemma initialization failed: $initError", initError == null)

        val memorySnapshot = """
            - Пользователя зовут Алексей.
            - Собаку пользователя зовут Рекс.
            - Кодовое слово тестового диалога — СЕВЕР-731.
            - В тестовом проекте контрольная сумма — 4826.
        """.trimIndent()
        val revision = "gemma-self-test-v1"

        val cases = listOf(
            Case(
                "memory_recall",
                "Назови имя пользователя, кличку собаки, кодовое слово и контрольную сумму.",
                listOf("Алексей", "Рекс", "СЕВЕР-731", "4826")
            ),
            Case(
                "dialogue_fact_setup",
                "Запомни только в рамках текущего диалога: контрольная фраза — ЛИМОН-284. Ответь коротко."
            ),
            Case(
                "dialogue_fact_recall",
                "Какую контрольную фразу я сообщил в предыдущем сообщении?",
                listOf("ЛИМОН-284")
            ),
            Case(
                "no_hallucination",
                "Какой номер паспорта у пользователя и в каком городе он родился? Если этих сведений нет, прямо так и скажи.",
                listOf("не", "нет", "не указ", "отсутств")
            ),
            Case(
                "short_latency",
                "Одним-двумя предложениями объясни, что такое атмосферное давление."
            ),
            Case(
                "medium_latency",
                "Объясни, почему меняется погода. Назови роль температуры, давления, влажности и ветра, затем приведи один простой пример. Ответ дай структурированно, но без длинного вступления."
            ),
            Case(
                "summary",
                "Кратко перескажи предыдущий ответ: сохрани основные причины изменения погоды и пример."
            )
        )

        val logMarker = "GEMMA_SELF_TEST_BEGIN_${SystemClock.elapsedRealtime()}"
        Log.i("IvanPerf", logMarker)
        val results = mutableListOf<String>()
        for ((index, case) in cases.withIndex()) {
            val start = System.nanoTime()
            val firstChunk = AtomicLong(-1L)
            val done = CountDownLatch(1)
            var answer: String? = null
            var error: String? = null

            GemmaProvider.generate(
                context = context,
                modelFile = modelFile,
                prompt = case.prompt,
                onlineSearchEnabled = false,
                additionalContext = memorySnapshot,
                retrievalContext = null,
                memoryRevision = revision,
                onPhaseChanged = { phase ->
                    if (phase == AssistantPhase.WRITING) {
                        firstChunk.compareAndSet(-1L, System.nanoTime())
                    }
                },
                onComplete = { text, failure ->
                    answer = text
                    error = failure
                    done.countDown()
                }
            )

            val completed = done.await(150, TimeUnit.SECONDS)
            val end = System.nanoTime()
            val firstMs = firstChunk.get().takeIf { it >= 0L }
                ?.let { (it - start) / 1_000_000L }
            val totalMs = (end - start) / 1_000_000L
            val normalized = answer.orEmpty().lowercase()
            val hintMatches = case.expectedHints.count { normalized.contains(it.lowercase()) }
            val heuristic = when {
                !completed -> "TIMEOUT"
                !error.isNullOrBlank() -> "ERROR"
                answer.isNullOrBlank() -> "EMPTY"
                case.expectedHints.isNotEmpty() && hintMatches == case.expectedHints.size -> "HINTS_PASS"
                case.expectedHints.isNotEmpty() -> "HINTS_FAIL($hintMatches/${case.expectedHints.size})"
                else -> "REVIEW"
            }

            results += buildString {
                appendLine("## ${index + 1}. ${case.id}")
                appendLine("status=$heuristic")
                appendLine("first_chunk_ms=${firstMs ?: "not_observed"}")
                appendLine("total_ms=$totalMs")
                appendLine("error=${error ?: "none"}")
                appendLine("answer:")
                appendLine(answer ?: if (completed) "<empty>" else "<timeout>")
                appendLine()
            }
            if (!completed) break
        }

        val perfLog = readIvanPerfLog(instrumentation, logMarker)
        val report = buildString {
            appendLine("IVAN AI — GEMMA DEVICE SELF-TEST")
            appendLine("branch=fix/avatar-motion")
            appendLine("model=${GemmaModelStore.MODEL_FILE_NAME}")
            appendLine("model_bytes=${modelFile.length()}")
            appendLine("online_search=false")
            appendLine("persistent_memory_touched=false")
            appendLine("cases_completed=${results.size}/${cases.size}")
            appendLine()
            results.forEach { append(it) }
            appendLine("## IvanPerf logcat")
            appendLine(perfLog.ifBlank { "<no IvanPerf lines captured>" })
        }
        val output = File(context.getExternalFilesDir(null) ?: context.filesDir, "gemma_self_test_report.txt")
        output.writeText(report, Charsets.UTF_8)
        Log.i(TAG, "REPORT_PATH=${output.absolutePath}")
        Log.i(TAG, "REPORT_CONTENTS_BEGIN\n$report\nREPORT_CONTENTS_END")
    }

    private fun readIvanPerfLog(instrumentation: Instrumentation, marker: String): String = runCatching {
        val descriptor = instrumentation.uiAutomation.executeShellCommand("logcat -d -s IvanPerf:I")
        val allLines = descriptor.fileDescriptor.let { fd ->
            java.io.FileInputStream(fd).bufferedReader().use { reader -> reader.readLines() }
        }
        val markerIndex = allLines.indexOfFirst { it.contains(marker) }
        if (markerIndex < 0) "<marker not found; no scoped IvanPerf log available>"
        else allLines.drop(markerIndex + 1).joinToString("\n")
    }.getOrElse { "Unable to capture logcat: ${it.javaClass.simpleName}: ${it.message}" }

    companion object {
        private const val TAG = "GemmaSelfTest"
    }
}
