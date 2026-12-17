package com.mirage.android.data

import com.mirage.engine.prompt.SharedNarrativePreset
import com.mirage.engine.prompt.SharedWorldBook
import com.mirage.engine.prompt.StoryResourceBinding
import com.mirage.engine.prompt.StoryResourceLibrary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 公共资源仓库的读写与共享状态更新。 */
class StoryResourcesRepositoryTest {

    private fun repositoryWith(initial: StoryResourceLibrary): Pair<StoryResourcesRepository, () -> StoryResourceLibrary> {
        var stored = initial
        val repository = StoryResourcesRepository(
            readStored = { stored },
            writeStored = { stored = it },
        )
        return repository to { stored }
    }

    @Test
    fun `创建时读取已保存的资源库`() {
        val saved = StoryResourceLibrary(books = listOf(SharedWorldBook("b1", "旧书")))
        val (repository, _) = repositoryWith(saved)

        assertEquals(saved, repository.library.value)
    }

    @Test
    fun `新增和覆盖世界书都会保存并发布`() {
        val (repository, stored) = repositoryWith(StoryResourceLibrary())

        repository.saveBook(SharedWorldBook("b1", "第一版"))
        repository.saveBook(SharedWorldBook("b1", "第二版"))

        assertEquals(listOf("第二版"), repository.library.value.books.map { it.name })
        assertEquals(repository.library.value, stored())
    }

    @Test
    fun `新增和覆盖预设不会互相重复`() {
        val (repository, stored) = repositoryWith(StoryResourceLibrary())
        val preset = SharedNarrativePreset("p1", "初稿", "前文")

        repository.savePreset(preset)
        repository.savePreset(preset.copy(name = "定稿"))

        assertEquals(listOf("定稿"), repository.library.value.presets.map { it.name })
        assertEquals(1, stored().presets.size)
    }

    @Test
    fun `绑定会去掉重复书本和不存在的资源`() {
        val initial = StoryResourceLibrary(
            books = listOf(SharedWorldBook("b1", "书")),
            presets = listOf(SharedNarrativePreset("p1", "预设", "内容")),
        )
        val (repository, _) = repositoryWith(initial)

        repository.bind(
            9L,
            StoryResourceBinding(bookIds = listOf("b1", "b1", "missing"), presetId = "missing"),
        )

        assertEquals(
            mapOf(9L to StoryResourceBinding(bookIds = listOf("b1"))),
            repository.library.value.bindings,
        )
    }

    @Test
    fun `空选择会清掉原来的绑定`() {
        val initial = StoryResourceLibrary(bindings = mapOf(9L to StoryResourceBinding(presetId = "p1")))
        val (repository, _) = repositoryWith(initial)

        repository.bind(9L, StoryResourceBinding(bookIds = listOf("missing"), presetId = "missing"))

        assertNull(repository.library.value.bindings[9L])
    }

    @Test
    fun `删除书本和预设会同步清理各张卡的选择`() {
        val initial = StoryResourceLibrary(
            books = listOf(SharedWorldBook("b1", "书一"), SharedWorldBook("b2", "书二")),
            presets = listOf(SharedNarrativePreset("p1", "预设一", "一"), SharedNarrativePreset("p2", "预设二", "二")),
            bindings = mapOf(
                1L to StoryResourceBinding(listOf("b1"), "p1"),
                2L to StoryResourceBinding(listOf("b2"), "p2"),
            ),
        )
        val (repository, stored) = repositoryWith(initial)

        repository.deleteBook("b1")
        repository.deletePreset("p2")

        assertEquals(emptyList(), stored().bindings.getValue(1L).bookIds)
        assertEquals("p1", stored().bindings.getValue(1L).presetId)
        assertEquals(emptyList(), repository.library.value.bindings.getValue(1L).bookIds)
        assertNull(repository.library.value.bindings.getValue(2L).presetId)
    }

    @Test
    fun `删除一张卡的绑定不会影响其它卡`() {
        val initial = StoryResourceLibrary(
            bindings = mapOf(
                1L to StoryResourceBinding(listOf("b1"), "p1"),
                2L to StoryResourceBinding(listOf("b2"), "p2"),
            ),
        )
        val (repository, stored) = repositoryWith(initial)

        repository.unbind(1L)

        assertNull(repository.library.value.bindings[1L])
        assertEquals(initial.bindings.getValue(2L), repository.library.value.bindings[2L])
        assertEquals(repository.library.value, stored())
    }
}
