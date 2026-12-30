package dev.reader.ai.api

import dev.reader.core.domain.model.ReaderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Провайдер удалённой LLM через OpenAI-совместимый эндпоинт (Ollama, LM Studio, llama-server).
 * Стриминг — SSE (`data: {...}` строки, завершение — `data: [DONE]`).
 */
class RemoteLlmProvider(
    private val baseUrl: String,
    private val model: String = DEFAULT_MODEL,
    private val apiKey: String? = null,
    private val client: OkHttpClient = OkHttpClient(),
) : LlmProvider {

    override val id: String get() = "remote:$baseUrl"

    /** Удалённая модель всегда «доступна»: на устройстве ничего не хранится. */
    override val isLoaded: Boolean get() = true

    override suspend fun load() {
        // no-op: соединение устанавливается на каждый запрос.
    }

    override suspend fun unload() {
        // no-op.
    }

    override fun complete(request: LlmRequest): Flow<String> = flow {
        val prompt = buildString {
            request.contextExcerpt?.takeIf { it.isNotBlank() }?.let {
                append("Контекст книги:\n")
                append(it)
                append("\n\n")
            }
            append(request.prompt)
        }

        val payload = buildJsonObject {
            put("model", JsonPrimitive(model))
            put("stream", JsonPrimitive(true))
            put("max_tokens", JsonPrimitive(request.maxTokens))
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", JsonPrimitive("user"))
                    put("content", JsonPrimitive(prompt))
                })
            })
        }.toString()

        val httpRequest = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/chat/completions")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .apply { apiKey?.takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") } }
            .build()

        client.newCall(httpRequest).execute().use { response ->
            if (!response.isSuccessful) {
                error("LLM-эндпоинт вернул ${response.code}")
            }
            val body = response.body ?: return@use
            val reader = body.charStream().buffered()
            while (true) {
                val line = reader.readLine() ?: break
                if (!line.startsWith(SSE_DATA_PREFIX)) continue
                val data = line.removePrefix(SSE_DATA_PREFIX).trim()
                if (data == SSE_DONE) break
                val token = runCatching {
                    Json.parseToJsonElement(data)
                        .jsonObject["choices"]
                        ?.jsonArray
                        ?.firstOrNull()
                        ?.jsonObject
                        ?.let { it["delta"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull }
                }.getOrNull()
                if (!token.isNullOrEmpty()) {
                    emit(token)
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    private companion object {
        const val SSE_DATA_PREFIX = "data: "
        const val SSE_DONE = "[DONE]"
    }
}

/**
 * Фабрика удалённого провайдера. Базовый URL по умолчанию — Ollama на машине-хосте
 * (10.0.2.2 — loopback хоста для Android-эмулятора); переопределяется настройками.
 */
class RemoteLlmProviderFactory(
    private val resolveBaseUrl: () -> String = { DEFAULT_REMOTE_BASE_URL },
) : LlmProviderFactory {

    override fun createIfEnabled(settings: ReaderSettings): LlmProvider? {
        if (!settings.aiEnabled) return null // требование: выключено — ничего не создаём и не грузим
        val baseUrl = settings.aiRemoteBaseUrl?.ifBlank { null } ?: resolveBaseUrl()
        return RemoteLlmProvider(baseUrl = baseUrl)
    }

    companion object {
        const val DEFAULT_REMOTE_BASE_URL = "http://10.0.2.2:11434/v1"
    }
}

const val DEFAULT_MODEL = "qwen2.5:3b-instruct"