package com.ivan.ai.plugins.catalog

import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** HTTPS-only client. Upstream provider credentials remain on the proxy server. */
class HttpsProxyAnswerProvider(private val endpoint: String) : OnlineAnswerProvider {
    @Volatile private var activeConnection: HttpsURLConnection? = null

    override fun isConfigured(): Boolean = runCatching {
        val url = URL(endpoint)
        url.protocol.equals("https", ignoreCase = true) && url.host.isNotBlank()
    }.getOrDefault(false)

    override fun answer(request: AiAnswerRequest): String? {
        check(isConfigured()) { "HTTPS proxy URL is not configured." }
        val connection = URL(endpoint).openConnection() as HttpsURLConnection
        activeConnection = connection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = AiAnswerRouter.ONLINE_TIMEOUT_MS.toInt()
            connection.readTimeout = AiAnswerRouter.ONLINE_TIMEOUT_MS.toInt()
            connection.doOutput = true
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val payload = JSONObject()
                .put("question", request.question)
                .put("grade", request.grade)
                .put("subject", request.subject)
                .put("mode", request.mode)
                .put("prompt", request.prompt)
                .toString()
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            if (status !in 200..299) {
                runCatching { connection.errorStream?.close() }
                throw IllegalStateException("Proxy HTTP $status")
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return parseAnswer(body)
        } finally {
            activeConnection = null
            connection.disconnect()
        }
    }

    override fun cancel() {
        activeConnection?.disconnect()
    }

    private fun parseAnswer(body: String): String? {
        if (body.isBlank()) return null
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return body.trim()
        for (key in listOf("answer", "output_text", "output", "text", "content")) {
            root.optString(key).takeIf { it.isNotBlank() && it != "null" }?.let { return it }
        }
        val choices = root.optJSONArray("choices")
        if (choices != null && choices.length() > 0) {
            val choice = choices.optJSONObject(0) ?: return null
            choice.optJSONObject("message")?.optString("content")
                ?.takeIf { it.isNotBlank() }?.let { return it }
            choice.optString("text").takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }
}
