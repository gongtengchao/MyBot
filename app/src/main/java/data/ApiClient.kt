package com.example.mybot.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 一轮对话：role 是 "user" 或 "assistant"；imageBase64 可选（多模态图片） */
data class ChatTurn(
    val role: String,
    val content: String,
    val imageBase64: String? = null
)

/** HTTP 错误（带状态码，方便判断该不该重试） */
class ApiException(val code: Int, val detail: String) : Exception("HTTP $code: $detail")

class ApiClient(private val config: Settings) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private fun buildRequest(history: List<ChatTurn>, stream: Boolean): Request {
        val base = config.baseUrl.trim().trimEnd('/')
        val messagesJson = JSONArray()
        for (turn in history) {
            val msg = JSONObject().apply {
                put("role", turn.role)
                val img = turn.imageBase64
                if (img != null) {
                    // 多模态：content 用数组 [ {text}, {image_url} ]
                    put("content", JSONArray().apply {
                        put(JSONObject().apply {
                            put("type", "text")
                            put("text", turn.content)
                        })
                        put(JSONObject().apply {
                            put("type", "image_url")
                            put("image_url", JSONObject().apply {
                                put("url", "data:image/jpeg;base64,$img")
                            })
                        })
                    })
                } else {
                    put("content", turn.content)
                }
            }
            messagesJson.put(msg)
        }
        val payload = JSONObject().apply {
            put("model", config.model)
            put("messages", messagesJson)
            if (stream) put("stream", true)
        }
        return Request.Builder()
            .url("$base/chat/completions")
            .addHeader("Authorization", "Bearer ${config.apiKey}")
            .post(payload.toString().toRequestBody(jsonType))
            .build()
    }

    /** 网络抖动 / 服务端 5xx / 限流 429 才重试；密钥或参数错了就别重试了 */
    private fun isRetryable(e: Throwable): Boolean = when (e) {
        is IOException -> true
        is ApiException -> e.code >= 500 || e.code == 429
        else -> false
    }

    /** 一次性：发整段历史，返回完整回复（失败自动重试，最多 3 次） */
    suspend fun chat(history: List<ChatTurn>): String = withContext(Dispatchers.IO) {
        var last: Exception? = null
        for (attempt in 0..2) {
            try {
                val text = client.newCall(buildRequest(history, stream = false)).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw ApiException(response.code, body.take(300))
                    JSONObject(body)
                        .getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .getString("content")
                }
                return@withContext text
            } catch (e: Exception) {
                last = e
                if (!isRetryable(e) || attempt == 2) throw e
                delay(1000L * (attempt + 1))
            }
        }
        throw last ?: IllegalStateException("未知错误")
    }

    /** 流式：边生成边吐出增量文本。还没出字就断线会自动重试 */
    fun chatStream(history: List<ChatTurn>): Flow<String> = flow {
        var attempt = 0
        while (true) {
            var received = false
            try {
                streamOnce(history) { chunk ->
                    received = true
                    emit(chunk)
                }
                return@flow
            } catch (e: Exception) {
                // 已经吐过字就不重试，避免同一条消息出现两遍
                if (!received && isRetryable(e) && attempt < 2) {
                    attempt++
                    delay(1000L * attempt)
                } else {
                    throw e
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun streamOnce(history: List<ChatTurn>, onChunk: suspend (String) -> Unit) {
        client.newCall(buildRequest(history, stream = true)).execute().use { response ->
            if (!response.isSuccessful) {
                throw ApiException(response.code, response.body?.string()?.take(300).orEmpty())
            }
            val source = response.body!!.source()
            while (true) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                val delta = try {
                    val obj = JSONObject(data)
                        .optJSONArray("choices")?.optJSONObject(0)
                        ?.optJSONObject("delta")?.opt("content")
                    if (obj is String) obj else ""
                } catch (_: Exception) { "" }
                if (delta.isNotEmpty()) onChunk(delta)
            }
        }
    }
}
