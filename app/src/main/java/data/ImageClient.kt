package com.example.mybot.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 文生图：硅基流动（SiliconFlow），模型 Kwai-Kolors/Kolors */
object ImageClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun generate(prompt: String, apiKey: String): Result<Bitmap> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) {
                return@withContext Result.failure(Exception("还没填画图 Key"))
            }
            try {
                val payload = JSONObject().apply {
                    put("model", "Kwai-Kolors/Kolors")
                    put("prompt", prompt)
                    put("image_size", "1024x1024")
                    put("batch_size", 1)
                    put("num_inference_steps", 20)
                    put("guidance_scale", 7.5)
                }
                val req = Request.Builder()
                    .url("https://api.siliconflow.cn/v1/images/generations")
                    .addHeader("Authorization", "Bearer $apiKey")
                    .post(payload.toString().toRequestBody(jsonType))
                    .build()

                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(Exception("HTTP ${resp.code}: ${body.take(200)}"))
                    }
                    val url = JSONObject(body)
                        .optJSONArray("images")?.optJSONObject(0)?.optString("url").orEmpty()
                    if (url.isBlank()) {
                        return@withContext Result.failure(Exception("没拿到图片地址：${body.take(200)}"))
                    }
                    client.newCall(Request.Builder().url(url).build()).execute().use { img ->
                        if (!img.isSuccessful) {
                            return@withContext Result.failure(Exception("下载图片失败 ${img.code}"))
                        }
                        val bytes = img.body?.bytes()
                            ?: return@withContext Result.failure(Exception("图片内容为空"))
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            ?: return@withContext Result.failure(Exception("图片解码失败"))
                        Result.success(bmp)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
