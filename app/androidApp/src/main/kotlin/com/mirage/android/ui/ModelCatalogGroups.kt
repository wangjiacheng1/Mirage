package com.mirage.android.ui

import com.mirage.engine.llm.ModelInfo

/** 选择器中的一个分组。收藏单独一组，组内条目仍保留原来的模型分组信息。 */
data class ModelGroup(
    val title: String?,
    val models: List<ModelInfo>,
)

/** 将长模型目录按名字前缀整理，收藏的模型只在置顶组出现一次。 */
internal fun groupedModels(models: List<ModelInfo>, favorites: Set<String>, fallbackGroup: String): List<ModelGroup> {
    val sorted = models.sortedBy { it.id.lowercase() }
    val favoriteModels = sorted.filter { it.id in favorites }
    val remaining = sorted.filterNot { it.id in favorites }
    return buildList {
        if (favoriteModels.isNotEmpty()) add(ModelGroup(title = null, models = favoriteModels))
        remaining.groupBy { model ->
            model.id.substringBefore('/', missingDelimiterValue = "").takeIf { it.isNotBlank() } ?: fallbackGroup
        }.toSortedMap(String.CASE_INSENSITIVE_ORDER).forEach { (group, entries) ->
            add(ModelGroup(title = group, models = entries))
        }
    }
}
