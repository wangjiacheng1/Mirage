package com.mirage.android.ui

import com.mirage.engine.llm.ModelInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 模型目录的分组与收藏排序。 */
class ModelCatalogGroupsTest {
    private val models = listOf(
        ModelInfo("zeta/z-last"),
        ModelInfo("alpha/a-regular"),
        ModelInfo("zeta/a-favorite"),
        ModelInfo("plain-model"),
    )

    @Test
    fun `收藏单独置顶且每个模型只出现一次`() {
        val groups = groupedModels(models, favorites = setOf("zeta/a-favorite"), fallbackGroup = "fixture")

        assertNull(groups.first().title)
        assertEquals(listOf("zeta/a-favorite"), groups.first().models.map { it.id })
        assertEquals(models.map { it.id }.toSet(), groups.flatMap { it.models }.map { it.id }.toSet())
        assertEquals(models.size, groups.sumOf { it.models.size })
    }

    @Test
    fun `没有斜杠时使用供应商分组且保持排序稳定`() {
        val groups = groupedModels(models, favorites = emptySet(), fallbackGroup = "fixture")

        assertEquals(listOf("alpha", "fixture", "zeta"), groups.map { it.title })
        assertEquals(listOf("alpha/a-regular", "plain-model", "zeta/a-favorite", "zeta/z-last"), groups.flatMap { it.models }.map { it.id })
    }
}
