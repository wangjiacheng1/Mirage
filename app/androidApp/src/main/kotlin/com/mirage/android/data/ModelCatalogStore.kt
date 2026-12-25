package com.mirage.android.data

import android.content.Context
import com.mirage.engine.llm.ModelInfo
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 每个服务商自己的模型目录与收藏，避免每次打开设置页都重新拉取全部模型。 */
class ModelCatalogStore(context: Context) {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun read(providerId: String): ModelCatalogCache = ModelCatalogCache(
        models = preferences.getString("$CATALOG_PREFIX$providerId", null)
            ?.let { text -> runCatching { json.decodeFromString<List<ModelInfo>>(text) }.getOrDefault(emptyList()) }
            .orEmpty(),
        favorites = preferences.getStringSet("$FAVORITE_PREFIX$providerId", emptySet()).orEmpty(),
    )

    fun write(providerId: String, models: List<ModelInfo>) {
        preferences.edit().putString("$CATALOG_PREFIX$providerId", json.encodeToString(models)).apply()
    }

    fun toggleFavorite(providerId: String, modelId: String): Set<String> {
        val current = read(providerId).favorites.toMutableSet()
        if (!current.add(modelId)) current.remove(modelId)
        preferences.edit().putStringSet("$FAVORITE_PREFIX$providerId", current).apply()
        return current
    }

    private companion object {
        const val FILE_NAME = "mirage_model_catalogs"
        const val CATALOG_PREFIX = "models."
        const val FAVORITE_PREFIX = "favorites."
    }
}

/** 一次从本地读出的模型目录与收藏。 */
data class ModelCatalogCache(
    val models: List<ModelInfo> = emptyList(),
    val favorites: Set<String> = emptySet(),
)
