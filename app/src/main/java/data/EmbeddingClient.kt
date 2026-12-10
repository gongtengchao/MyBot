package com.example.mybot.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

object EmbeddingClient {

    private const val URL = "https://api.siliconflow.cn/v1/embeddings"
    private const val MODEL = "BAAI/bge-m3"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val mediaType = "application/json; charset=utf-8".toMediaType()

    /** 批量把文字转成向量；返回顺序与入参一致 */
    suspend fun embed(apiKey: String, texts: List<String>): List<FloatArray> =
        withContext(Dispatchers.IO) {
            require(texts.isNotEmpty()) { "texts 不能为空" }
            val payload = JSONObject().apply {
                put("model", MODEL)
                put("input", JSONArray(texts))
                put("encoding_format", "float")
            }.toString().toRequestBody(mediaType)

            val req = Request.Builder()
                .url(URL)
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("Content-Type", "application/json")
                .post(payload)
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("embedding ${resp.code}: ${raw.take(200)}")

                val data = JSONObject(raw).getJSONArray("data")
                val out = arrayOfNulls<FloatArray>(texts.size)
                for (i in 0 until data.length()) {
                    val item = data.getJSONObject(i)
                    val idx = item.optInt("index", i)
                    val arr = item.getJSONArray("embedding")
                    val f = FloatArray(arr.length()) { arr.getDouble(it).toFloat() }
                    if (idx in out.indices) out[idx] = f
                }
                out.filterNotNull()
            }
        }

    /** 余弦相似度，0~1 越大越像 */
    fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f; var na = 0f; var nb = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        if (na == 0f || nb == 0f) return 0f
        return dot / (sqrt(na) * sqrt(nb))
    }

    /** 存进数据库用：FloatArray -> BLOB */
    fun toBytes(v: FloatArray): ByteArray {
        val buf = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        v.forEach { buf.putFloat(it) }
        return buf.array()
    }

    /** 读出来用：BLOB -> FloatArray */
    fun fromBytes(b: ByteArray): FloatArray {
        val buf = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(b.size / 4)
        for (i in out.indices) out[i] = buf.getFloat()
        return out
    }
}
