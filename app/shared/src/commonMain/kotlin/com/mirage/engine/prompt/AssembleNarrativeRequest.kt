package com.mirage.engine.prompt

import com.mirage.engine.card.CharacterCard
import com.mirage.engine.llm.ChatMessage
import com.mirage.engine.llm.ChatRole
import com.mirage.engine.state.StateValue

/** 拼出这一轮真正要发给模型的全部消息。 */
fun assembleNarrativeRequest(
    card: CharacterCard,
    history: List<ChatMessage>,
    newInput: String?,
    recentTexts: List<String>,
    stateValues: Map<String, StateValue> = emptyMap(),
    globalPreset: String? = null,
    storySummary: String? = null,
    storyResources: StoryResourceSnapshot = StoryResourceSnapshot(),
    userName: String = CardPromptAssembler.DEFAULT_USER_NAME,
): TokenFit {
    val prompt = CardPromptAssembler.buildNarrativePrompt(
        card = card,
        recentTexts = recentTexts,
        stateValues = stateValues,
        userName = userName,
        globalPreset = globalPreset,
        storySummary = storySummary,
        storyResources = storyResources,
    )
    val tail = buildList {
        newInput?.let { add(ChatMessage(ChatRole.User, it)) }
        prompt.trailingSystemMessage?.let { add(it) }
        // 公共预设的后段紧跟玩家输入，卡自己的队尾要求再之后生效。
        storyResources.preset?.trailingText?.trim()?.takeIf { it.isNotEmpty() }?.let {
            add(ChatMessage(ChatRole.User, CardMacros.expand(it, userName, card.name)))
        }
    }
    return TokenBudget.fit(
        leading = prompt.systemMessages,
        history = history,
        tail = tail,
        examples = prompt.exampleMessages,
    )
}
