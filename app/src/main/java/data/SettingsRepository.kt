package com.example.mybot.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

data class Settings(
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    val imageApiKey: String = ""
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val BASE_URL = stringPreferencesKey("base_url")
        val API_KEY = stringPreferencesKey("api_key")
        val MODEL = stringPreferencesKey("model")
        val IMAGE_API_KEY = stringPreferencesKey("image_api_key")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            baseUrl = p[Keys.BASE_URL] ?: "",
            apiKey = p[Keys.API_KEY] ?: "",
            model = p[Keys.MODEL] ?: "",
            imageApiKey = p[Keys.IMAGE_API_KEY] ?: ""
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
}
