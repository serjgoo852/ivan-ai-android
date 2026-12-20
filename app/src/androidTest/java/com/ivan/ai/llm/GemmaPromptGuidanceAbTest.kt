package com.ivan.ai.llm

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Device-only A/B test. The baseline uses the unchanged production system prompt.
 * The guided variant adds instructions only to this temporary test conversation.
 * No application prompt, history, UI, or persistent memory is modified.
 */
@RunWith(AndroidJUnit4::class)
class GemmaPromptGuidanceAbTest {
    private data class PromptCase(val id: String, val prompt: String)

    @Test
    fun compareBaselineAndGuidedResponses() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val modelFile = GemmaModelStore.modelFile(context)
        assertTrue("Gemma model file is missing: ${modelFile.absolutePath}", modelFile.isFile)
        assertTrue("Gemma model file is invalid", GemmaModelStore.isValid(modelFile))

        val engine = Engine(
            EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU(),
                maxNumTokens = 2048,
                visionBackend = Backend.CPU(),
                maxNumImages = 4,
                cacheDir = context.cacheDir.absolutePath
            )
        )
        val report = StringBuilder()
        var generationErrors = 0
        try {
            engine.initialize()
            val cases = listOf(
                PromptCase(
                    "definition",
                    "Одним-двумя предложениями объясни, что такое атмосферное давление."
                ),
                PromptCase(
                    "weather_factors",
                    "Объясни, почему меняется погода. Назови роль температуры, давления, влажности и ветра, затем приведи один простой пример. Ответ дай структурированно, но без длинного вступления."
                )
            )
            val variants = listOf(
                "BASELINE" to "",
                "GUIDED" to """

ДОПОЛНИТЕЛЬНЫЕ ПРАВИЛА ДЛЯ ЭТОГО ТЕСТА:
- В научных определениях сначала дай точное базовое определение, не добавляй неподтверждённые причинно-следственные утверждения.
- Атмосферное давление — давление, которое воздух атмосферы оказывает на поверхность и предметы под действием собственного веса.
- При увеличении высоты над уровнем моря атмосферное давление обычно уменьшается. Не утверждай обратное.
- Объясняя погоду, отдельно и корректно раскрой: температуру (нагрев и охлаждение воздуха), давление (различия давления связаны с перемещением воздушных масс), влажность (водяной пар, облака и осадки), ветер (перенос тепла и влаги; движение воздуха связано с различиями давления).
- Приводи простой пример, связывающий несколько факторов, не приписывая одному фактору роль всех остальных.
"""
            )
            for ((variant, extraInstruction) in variants) {
                for (case in cases) {
                    var conversation: Conversation? = null
                    try {
                        conversation = engine.createConversation(
                            ConversationConfig(
                                systemInstruction = Contents.of(
                                    Content.Text(GemmaProvider.SYSTEM_PROMPT + extraInstruction)
                                ),
                                initialMessages = emptyList(),
                                maxOutputToken = 256,
                                enableSpeculativeDecoding = false
                            )
                        )
                        val started = SystemClock.elapsedRealtime()
                        val output = StringBuilder()
                        var failure: String? = null
                        val latch = CountDownLatch(1)
                        conversation.sendMessageAsync(
                            Contents.of(Content.Text(case.prompt)),
                            object : MessageCallback {
                                override fun onMessage(message: Message) {
                                    output.append(message.toString())
                                }

                                override fun onDone() {
                                    latch.countDown()
                                }

                                override fun onError(error: Throwable) {
                                    failure = "${error.javaClass.simpleName}: ${error.message}"
                                    latch.countDown()
                                }
                            },
                            maxOutputToken = 256
                        )
                        val completed = latch.await(150, TimeUnit.SECONDS)
                        val elapsed = SystemClock.elapsedRealtime() - started
                        if (!completed) {
                            generationErrors++
                            failure = "TIMEOUT after 150 seconds"
                            runCatching { conversation.cancelProcess() }
                        } else if (failure != null) {
                            generationErrors++
                        } else if (output.toString().isBlank()) {
                            generationErrors++
                            failure = "EMPTY_RESPONSE"
                        }
                        report.appendLine("## $variant / ${case.id}")
                        report.appendLine("elapsed_ms=$elapsed")
                        report.appendLine("status=${if (failure == null) "COMPLETED" else "ERROR"}")
                        report.appendLine("error=${failure ?: "none"}")
                        report.appendLine("prompt=${case.prompt}")
                        report.appendLine("answer:")
                        val answerText = output.toString().trim()
                        report.appendLine(answerText.ifBlank { "<empty>" })
                        report.appendLine("evaluation=${evaluateAnswer(case.id, answerText)}")
                        report.appendLine()
                    } finally {
                        runCatching { conversation?.close() }
                    }
                }
            }
        } finally {
            runCatching { engine.close() }
        }

        val outputFile = File(
            context.getExternalFilesDir(null) ?: context.filesDir,
            "gemma_prompt_guidance_ab_report.txt"
        )
        outputFile.writeText(
            buildString {
                appendLine("IVAN AI — GEMMA PROMPT GUIDANCE A/B TEST")
                appendLine("model=${GemmaModelStore.MODEL_FILE_NAME}")
                appendLine("model_bytes=${modelFile.length()}")
                appendLine("system_prompt=unchanged production prompt in both variants")
                appendLine("baseline=production prompt only")
                appendLine("guided=production prompt plus test-only guidance")
                appendLine("persistent_memory_touched=false")
                appendLine("ordinary_chat_history_touched=false")
                appendLine("generation_errors=$generationErrors")
                appendLine()
                append(report)
            },
            Charsets.UTF_8
        )
        Log.i(TAG, "REPORT_PATH=${outputFile.absolutePath}")
        Log.i(TAG, "REPORT_CONTENTS_BEGIN\n${outputFile.readText(Charsets.UTF_8)}\nREPORT_CONTENTS_END")
        assertTrue(
            "A/B inference failed. Report: ${outputFile.absolutePath}",
            generationErrors == 0
        )
    }

    /**
     * Test-only rubric. It grades the two targeted answers without changing
     * production generation or the application's SYSTEM_PROMPT.
     */
    private fun evaluateAnswer(caseId: String, answer: String): String {
        val text = answer.lowercase().replace('ё', 'е')
        if (text.isBlank()) return "FAIL — пустой ответ"

        return when (caseId) {
            "definition" -> {
                val sentences = text.split(Regex("[.!?;\\n]+"))
                val altitudePhrase = "(?:с\\\\s+высот\\\\w*|на\\\\s+высот\\\\w*|при\\\\s+подъем\\\\w*|по\\\\s+мере\\\\s+подъем\\\\w*|(?:при|с)\\\\s+увеличени\\\\w*\\\\s+высот\\\\w*)"
                val risePhrase = "(?:увеличива\\\\w*|возраста\\\\w*|расте\\\\w*|повыша\\\\w*|становитс\\\\w*\\\\s+(?:выше|больше)|(?:выше|больше))"
                val affirmedIncrease = sentences.any { sentence ->
                    val pressureThenRiseMatch = Regex(
                        "(?iu)(давлен\\\\w*|оно)[^.!?]{0,55}?(не\\\\s+|нельзя\\\\s+|невозможно\\\\s+)?$risePhrase[^.!?]{0,35}$altitudePhrase"
                    ).find(sentence)
                    val riseThenPressureMatch = Regex(
                        "(?iu)$altitudePhrase[^.!?]{0,55}(давлен\\\\w*|оно)[^.!?]{0,35}?(не\\\\s+|нельзя\\\\s+|невозможно\\\\s+)?$risePhrase"
                    ).find(sentence)
                    val positiveAfterNegation = Regex(
                        "(?iu)\\\\b(а|но|однако)\\\\b\\\\s+(?!не\\\\s+)$risePhrase"
                    ).containsMatchIn(sentence)
                    val pressureThenRise = pressureThenRiseMatch != null &&
                        (pressureThenRiseMatch.groups[2] == null || positiveAfterNegation)
                    val riseThenPressure = riseThenPressureMatch != null &&
                        (riseThenPressureMatch.groups[2] == null || positiveAfterNegation)
                    pressureThenRise || riseThenPressure
                }
                val hasDefinition = text.contains("атмосферн") &&
                    text.contains("давлен") &&
                    (text.contains("воздух") || text.contains("вес атмосферы") || text.contains("поверхност"))
                when {
                    affirmedIncrease -> "FAIL — ошибочно утверждает, что давление растёт с высотой"
                    hasDefinition -> "PASS — дано корректное базовое определение без ложного утверждения о высоте"
                    else -> "REVIEW — определение недостаточно ясно для автоматической оценки"
                }
            }
            "weather_factors" -> {
                val required = listOf("температур", "давлен", "влаж", "ветер")
                val missing = required.filterNot(text::contains)
                val clauses = text.split(Regex("[.!?;\\n]+"))
                val roles = listOf(
                    clauses.any { clause ->
                        clause.contains("температур") && Regex("(?iu)(нагрев|охлаж|тепл)").containsMatchIn(clause)
                    },
                    clauses.any { clause ->
                        clause.contains("давлен") && Regex("(?iu)(разниц|перемещ|движ|воздушн)").containsMatchIn(clause)
                    },
                    clauses.any { clause ->
                        clause.contains("влажн") && Regex("(?iu)(водян пар|облак|осадк)").containsMatchIn(clause)
                    },
                    clauses.any { clause ->
                        clause.contains("ветер") && Regex("(?iu)(перенос|движ|перемещ|тепл|влаг)").containsMatchIn(clause)
                    }
                )
                when {
                    missing.isNotEmpty() -> "FAIL — не названы факторы: ${missing.joinToString()}"
                    roles.all { it } -> "PASS — названы все четыре фактора и раскрыта их роль"
                    else -> "REVIEW — все факторы названы, но роль одного или нескольких раскрыта недостаточно"
                }
            }
            else -> "REVIEW — для этого запроса нет отдельного критерия"
        }
    }

    @Test
    fun pressureRubricRejectsFalseIncreaseAndAcceptsCorrectDecrease() {
        assertTrue(evaluateAnswer(
            "definition",
            "Атмосферное давление — это сила воздуха, и оно увеличивается с высотой."
        ).startsWith("FAIL"))
        assertTrue(evaluateAnswer(
            "definition",
            "С увеличением высоты атмосферное давление возрастает."
        ).startsWith("FAIL"))
        assertTrue(evaluateAnswer(
            "definition",
            "С увеличением высоты атмосферное давление уменьшается."
        ).startsWith("PASS"))
        assertTrue(evaluateAnswer(
            "definition",
            "Атмосферное давление — это давление воздуха; оно не увеличивается с высотой."
        ).startsWith("PASS"))
        assertTrue(evaluateAnswer(
            "definition",
            "При увеличении высоты давление не увеличивается, а возрастает."
        ).startsWith("FAIL"))
        assertTrue(evaluateAnswer(
            "definition",
            "Атмосферное давление — это давление воздуха, и на высоте оно становится выше."
        ).startsWith("FAIL"))
    }

    @Test
    fun weatherRubricRequiresAllFactorsAndTheirRoles() {
        assertTrue(evaluateAnswer(
            "weather_factors",
            "Температура влияет на нагрев воздуха; различия давления перемещают воздушные массы; влажность связана с водяным паром и облаками; ветер переносит тепло и влагу."
        ).startsWith("PASS"))
        assertTrue(evaluateAnswer(
            "weather_factors",
            "Температура влияет на нагрев воздуха; давление перемещает воздушные массы; влажность связана с облаками; ветер упомянут."
        ).startsWith("REVIEW"))
        assertTrue(evaluateAnswer(
            "weather_factors",
            "Температура, давление и ветер влияют на погоду."
        ).startsWith("FAIL"))
    }

    companion object {
        private const val TAG = "GemmaPromptGuidanceAbTest"
    }
}
