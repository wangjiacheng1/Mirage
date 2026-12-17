package com.mirage.engine.prompt

import com.mirage.engine.card.WorldBookEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 公共世界书里可加入正文的普通条目。 */
@Serializable
data class SharedWorldEntry(
    val title: String = "",
    val content: String = "",
    val keys: List<String> = emptyList(),
    val constant: Boolean = false,
    val enabled: Boolean = true,
    val secondaryKeys: List<String> = emptyList(),
    val selectiveLogic: Int = 0,
    val scanDepth: Int? = null,
) {
    internal fun toPromptEntry() = WorldBookEntry(
        keys = keys, content = content, comment = title, constant = constant, enabled = enabled,
        secondaryKeys = secondaryKeys, selective = secondaryKeys.isNotEmpty(), selectiveLogic = selectiveLogic, scanDepth = scanDepth,
    )
}

/** 一份可以绑定给多张卡的世界书。 */
@Serializable
data class SharedWorldBook(
    val id: String,
    val name: String,
    val entries: List<SharedWorldEntry> = emptyList(),
    val scanDepth: Int? = null,
)

/** 一份可以被多张卡选为默认项的正文预设。 */
@Serializable
data class SharedNarrativePreset(
    val id: String,
    val name: String,
    val text: String,
    /** 紧跟在本轮玩家输入之后的要求；没填时不增加消息。 */
    val trailingText: String = "",
)

/** 一张卡对公共资源的选择。 */
@Serializable
data class StoryResourceBinding(val bookIds: List<String> = emptyList(), val presetId: String? = null)

/** 独立保存的资源和卡片绑定。 */
@Serializable
data class StoryResourceLibrary(
    val books: List<SharedWorldBook> = emptyList(),
    val presets: List<SharedNarrativePreset> = emptyList(),
    val bindings: Map<Long, StoryResourceBinding> = emptyMap(),
) {
    fun encode(): String = storyResourceJson.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String?): StoryResourceLibrary = text?.let {
            runCatching { storyResourceJson.decodeFromString(serializer(), it) }.getOrNull()
        } ?: StoryResourceLibrary()
    }

    /** 取出开这一局实际要用的资源内容。 */
    fun snapshotFor(cardId: Long): StoryResourceSnapshot {
        val binding = bindings[cardId] ?: return StoryResourceSnapshot()
        return StoryResourceSnapshot(
            books = binding.bookIds.distinct().mapNotNull { id -> books.firstOrNull { it.id == id } },
            preset = presets.firstOrNull { it.id == binding.presetId },
        )
    }

    /** 删掉公共书，同时清掉卡上对它的引用，不动已开局的内容。 */
    fun withoutBook(id: String) = copy(
        books = books.filterNot { it.id == id },
        bindings = bindings.mapValues { (_, binding) -> binding.copy(bookIds = binding.bookIds - id) },
    )

    /** 删掉公共预设，同时清掉选了它的卡，不动已开局的内容。 */
    fun withoutPreset(id: String) = copy(
        presets = presets.filterNot { it.id == id },
        bindings = bindings.mapValues { (_, binding) ->
            if (binding.presetId == id) binding.copy(presetId = null) else binding
        },
    )
}

/** 一局开场时实际使用的公共资源。 */
@Serializable
data class StoryResourceSnapshot(
    val books: List<SharedWorldBook> = emptyList(),
    val preset: SharedNarrativePreset? = null,
) {
    fun encodeOrNull(): String? = if (books.isEmpty() && preset == null) null
        else storyResourceJson.encodeToString(serializer(), this)

    companion object {
        fun decode(text: String?): StoryResourceSnapshot = text?.let {
            runCatching { storyResourceJson.decodeFromString(serializer(), it) }.getOrNull()
        } ?: StoryResourceSnapshot()
    }
}

internal val storyResourceJson = Json { ignoreUnknownKeys = true }
