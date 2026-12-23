package com.example.mybot.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import androidx.datastore.preferences.core.booleanPreferencesKey

private val Context.dataStore by preferencesDataStore(name = "settings")

/** 根据 Base URL 判断服务商；认不出返回空串 */
fun providerOf(baseUrl: String): String = when {
    baseUrl.contains("deepseek") -> "deepseek"
    baseUrl.contains("siliconflow") -> "siliconflow"
    baseUrl.contains("moonshot") -> "moonshot"
    baseUrl.contains("dashscope") -> "dashscope"
    else -> ""
}

data class Settings(
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    val imageApiKey: String = "",
    val providerKeys: Map<String, String> = emptyMap(),
    val persona: String = "",
    val multiBubble: Boolean = true,
    val thinking: Boolean = false,
    val avatarPath: String = ""
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val BASE_URL = stringPreferencesKey("base_url")
        val API_KEY = stringPreferencesKey("api_key")
        val PERSONA = stringPreferencesKey("persona")
        val MODEL = stringPreferencesKey("model")
        val IMAGE_API_KEY = stringPreferencesKey("image_api_key")
        val KEY_DEEPSEEK = stringPreferencesKey("api_key_deepseek")
        val KEY_SILICONFLOW = stringPreferencesKey("api_key_siliconflow")
        val KEY_MOONSHOT = stringPreferencesKey("api_key_moonshot")
        val KEY_DASHSCOPE = stringPreferencesKey("api_key_dashscope")
        val MULTI_BUBBLE = booleanPreferencesKey("multi_bubble")
        val THINKING = booleanPreferencesKey("thinking")
        val AVATAR_PATH = stringPreferencesKey("avatar_path")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            baseUrl = p[Keys.BASE_URL] ?: "",
            apiKey = p[Keys.API_KEY] ?: "",
            model = p[Keys.MODEL] ?: "",
            imageApiKey = p[Keys.IMAGE_API_KEY] ?: "",
            persona = p[Keys.PERSONA] ?: "",
            multiBubble = p[Keys.MULTI_BUBBLE] ?: true,
            thinking = p[Keys.THINKING] ?: false,
            avatarPath = p[Keys.AVATAR_PATH] ?: "",
            providerKeys = listOf(
                "deepseek" to (p[Keys.KEY_DEEPSEEK] ?: ""),
                "siliconflow" to (p[Keys.KEY_SILICONFLOW] ?: ""),
                "moonshot" to (p[Keys.KEY_MOONSHOT] ?: ""),
                "dashscope" to (p[Keys.KEY_DASHSCOPE] ?: "")
            ).filter { it.second.isNotBlank() }.toMap()
        )
    }

    suspend fun save(baseUrl: String, apiKey: String, model: String, imageApiKey: String) {
        context.dataStore.edit { p ->
            p[Keys.BASE_URL] = baseUrl
            p[Keys.API_KEY] = apiKey
            p[Keys.MODEL] = model
            p[Keys.IMAGE_API_KEY] = imageApiKey
        }
    }

    /** 把 key 记到对应服务商的槽位里，下次点预设能自动带出来 */
    suspend fun saveKey(provider: String, key: String) {
        val k = when (provider) {
            "deepseek" -> Keys.KEY_DEEPSEEK
            "siliconflow" -> Keys.KEY_SILICONFLOW
            "moonshot" -> Keys.KEY_MOONSHOT
            "dashscope" -> Keys.KEY_DASHSCOPE
            else -> return
        }
        context.dataStore.edit { p -> p[k] = key }
    }

    suspend fun savePersona(text: String) {
        context.dataStore.edit { p -> p[Keys.PERSONA] = text }
    }

    suspend fun saveMultiBubble(on: Boolean) {
        context.dataStore.edit { p -> p[Keys.MULTI_BUBBLE] = on }
    }

    suspend fun saveThinking(on: Boolean) {
        context.dataStore.edit { p -> p[Keys.THINKING] = on }
    }

    suspend fun saveAvatar(path: String) {
        context.dataStore.edit { p -> p[Keys.AVATAR_PATH] = path }
    }
}
