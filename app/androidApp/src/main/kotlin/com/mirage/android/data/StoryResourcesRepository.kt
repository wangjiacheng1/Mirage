package com.mirage.android.data

import com.mirage.engine.prompt.SharedNarrativePreset
import com.mirage.engine.prompt.SharedWorldBook
import com.mirage.engine.prompt.StoryResourceBinding
import com.mirage.engine.prompt.StoryResourceLibrary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 公共资源库的唯一状态入口。
 *
 * 角色页改资源、聊天页开新局和删卡都读同一份状态。写入时先存本机再发布新值，
 * 任何一个入口改完之后，其它页面不用互相通知，也不会各自留着一份旧副本。
 *
 * 构造时传入读写函数是为了在 JVM 测试里使用内存存储；真机仍由 SharedPreferences 落盘。
 */
class StoryResourcesRepository(
    readStored: () -> StoryResourceLibrary,
    private val writeStored: (StoryResourceLibrary) -> Unit,
) {
    constructor(store: StoryResourceStore) : this(store::read, store::write)

    private val _library = MutableStateFlow(readStored())

    /** 当前公共资源库。所有需要它的界面与局中逻辑都观察这一份。 */
    val library: StateFlow<StoryResourceLibrary> = _library.asStateFlow()

    /** 新增或替换一本公共世界书。 */
    fun saveBook(book: SharedWorldBook) = change { current ->
        current.copy(books = if (current.books.any { it.id == book.id }) {
            current.books.map { if (it.id == book.id) book else it }
        } else current.books + book)
    }

    /** 新增或替换一份公共正文预设。 */
    fun savePreset(preset: SharedNarrativePreset) = change { current ->
        current.copy(presets = if (current.presets.any { it.id == preset.id }) {
            current.presets.map { if (it.id == preset.id) preset else it }
        } else current.presets + preset)
    }

    /** 删除公共书，同时清掉各张卡上对它的引用。 */
    fun deleteBook(id: String) = change { it.withoutBook(id) }

    /** 删除公共预设，同时清掉各张卡上对它的引用。 */
    fun deletePreset(id: String) = change { it.withoutPreset(id) }

    /**
     * 记下一张卡以后开局要用的公共资源。
     *
     * 不存在的资源和重复的书引用在这里过滤掉。一个有效选择都没有时删除整条绑定，
     * 这样空绑定与从未绑定走同一条开局分支。
     */
    fun bind(cardId: Long, binding: StoryResourceBinding) = change { current ->
        val valid = StoryResourceBinding(
            bookIds = binding.bookIds.distinct().filter { id -> current.books.any { it.id == id } },
            presetId = binding.presetId?.takeIf { id -> current.presets.any { it.id == id } },
        )
        current.copy(
            bindings = if (valid == StoryResourceBinding()) {
                current.bindings - cardId
            } else {
                current.bindings + (cardId to valid)
            },
        )
    }

    /** 删除角色卡时顺带删掉它以后的资源选择，不改已经开局时保存的快照。 */
    fun unbind(cardId: Long) = change { current ->
        current.copy(bindings = current.bindings - cardId)
    }

    /** 同一次修改同时完成本机保存和界面状态更新。 */
    private fun change(transform: (StoryResourceLibrary) -> StoryResourceLibrary) {
        val updated = transform(_library.value)
        writeStored(updated)
        _library.value = updated
    }
}
