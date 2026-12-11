package com.ivan.ai.llm

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

object GemmaProvider {
    enum class Status { NOT_DOWNLOADED, INITIALIZING, READY, ERROR }
    data class Snapshot(val status: Status, val error: String? = null)

    private const val CONTEXT_TOKENS = 2048
    private const val MAX_OUTPUT_TOKENS = 256
    private const val GENERATION_TIMEOUT_MS = 120_000L
    private const val SYSTEM_PROMPT = """
Ты — Иван, русскоязычный интеллектуальный помощник.
Отвечай грамотным, естественным и живым русским языком, без канцелярита,
шаблонных фраз и искусственной «роботизированной» манеры.
Пиши ясно и по существу; объясняй ход решения, когда это помогает понять ответ.
Сохраняй смысл и контекст предыдущих сообщений.
Не выдумывай факты, даты, цитаты, источники или ссылки. Если не уверен или
не знаешь ответа, прямо скажи об этом и отдели известное от предположения.
Учитывай язык сообщения: отвечай на нём, если пользователь явно не просит иначе.
"""

    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Gemma-LiteRT-CPU").apply { priority = Thread.NORM_PRIORITY - 1 }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var snapshot = Snapshot(Status.NOT_DOWNLOADED)
    @Volatile private var busy = false
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var loadedPath: String? = null

    fun currentSnapshot(): Snapshot = snapshot

    fun initialize(context: Context, modelFile: File, onComplete: ((Boolean, String?) -> Unit)? = null) {
        executor.execute {
            try {
                initializeInternal(context.applicationContext, modelFile)
                onComplete?.let { mainHandler.post { it(true, null) } }
            } catch (error: Throwable) {
                val message = userFacingError(error)
                setStatus(Status.ERROR, message)
                onComplete?.let { mainHandler.post { it(false, message) } }
            }
        }
    }

    fun generate(context: Context, modelFile: File, prompt: String, onComplete: (String?, String?) -> Unit) {
        executor.execute {
            if (busy) {
                deliver(onComplete, null, "Gemma уже формирует ответ. Дождитесь завершения.")
                return@execute
            }
            try {
                if (conversation == null || loadedPath != modelFile.absolutePath) {
                    initializeInternal(context.applicationContext, modelFile)
                }
                val activeConversation = conversation ?: error("Сеанс Gemma не создан.")
                busy = true
                setStatus(Status.READY)
                val output = StringBuilder()
                val completed = AtomicBoolean(false)
                val timeout = Runnable {
                    executor.execute {
                        if (completed.compareAndSet(false, true)) {
                            runCatching { conversation?.cancelProcess() }
                            busy = false
                            val message = "Генерация превысила лимит ожидания 120 секунд."
                            setStatus(Status.ERROR, message)
                            deliver(onComplete, null, message)
                        }
                    }
                }
                mainHandler.postDelayed(timeout, GENERATION_TIMEOUT_MS)
                activeConversation.sendMessageAsync(
                    Contents.of(prompt),
                    object : MessageCallback {
                        override fun onMessage(message: Message) { output.append(message.toString()) }
                        override fun onDone() {
                            executor.execute {
                                if (completed.compareAndSet(false, true)) {
                                    mainHandler.removeCallbacks(timeout)
                                    busy = false
                                    setStatus(Status.READY)
                                    val answer = output.toString().trim()
                                    if (answer.isBlank()) deliver(onComplete, null, "Gemma вернула пустой ответ. Попробуйте переформулировать запрос.")
                                    else deliver(onComplete, answer, null)
                                }
                            }
                        }
                        override fun onError(error: Throwable) {
                            executor.execute {
                                if (completed.compareAndSet(false, true)) {
                                    mainHandler.removeCallbacks(timeout)
                                    busy = false
                                    val message = userFacingError(error)
                                    setStatus(Status.ERROR, message)
                                    deliver(onComplete, null, message)
                                }
                            }
                        }
                    },
                    maxOutputToken = MAX_OUTPUT_TOKENS
                )
            } catch (error: Throwable) {
                busy = false
                val message = userFacingError(error)
                setStatus(Status.ERROR, message)
                deliver(onComplete, null, message)
            }
        }
    }

    private fun initializeInternal(context: Context, file: File) {
        if (conversation != null && loadedPath == file.absolutePath) {
            setStatus(Status.READY)
            return
        }
        check(!busy) { "Дождитесь завершения текущего ответа перед сменой модели." }
        releaseLoadedEngine()
        setStatus(Status.INITIALIZING)
        check(file.isFile) { context.getString(com.ivan.ai.R.string.model_not_available) }
        check(file.length() == GemmaModelStore.MODEL_SIZE_BYTES &&
            GemmaModelStore.sha256(file) == GemmaModelStore.MODEL_SHA256) {
            context.getString(com.ivan.ai.R.string.model_invalid_file)
        }

        val candidate = Engine(
            EngineConfig(
                modelPath = file.absolutePath,
                backend = Backend.CPU(),
                maxNumTokens = CONTEXT_TOKENS,
                cacheDir = context.cacheDir.absolutePath
            )
        )
        candidate.initialize()
        engine = candidate
        try {
            conversation = candidate.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(SYSTEM_PROMPT),
                    maxOutputToken = MAX_OUTPUT_TOKENS,
                    enableSpeculativeDecoding = false
                )
            )
            loadedPath = file.absolutePath
            setStatus(Status.READY)
        } catch (error: Throwable) {
            candidate.close()
            engine = null
            conversation = null
            loadedPath = null
            throw error
        }
    }

    private fun releaseLoadedEngine() {
        conversation?.close()
        conversation = null
        engine?.close()
        engine = null
        loadedPath = null
    }

    private fun deliver(callback: (String?, String?) -> Unit, answer: String?, error: String?) {
        mainHandler.post { callback(answer, error) }
    }

    private fun setStatus(status: Status, error: String? = null) {
        snapshot = Snapshot(status, error)
    }

    private fun userFacingError(error: Throwable): String {
        val detail = error.message?.takeIf { it.isNotBlank() }
        return when (error) {
            is OutOfMemoryError -> "Недостаточно оперативной памяти для запуска Gemma. Закройте другие приложения и повторите попытку."
            else -> "Ошибка LiteRT-LM: ${detail ?: error.javaClass.simpleName}"
        }
    }
}
