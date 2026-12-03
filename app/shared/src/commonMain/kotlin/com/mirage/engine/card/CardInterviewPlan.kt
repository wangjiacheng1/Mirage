package com.mirage.engine.card

import com.mirage.engine.llm.ChatMessage
import com.mirage.engine.llm.ChatRole
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 生成前要谈清楚的内容。新增会影响玩法的 AI 建卡字段时，在这里登记。 */
enum class CardInterviewTopic(val key: String, internal val guidance: String) {
    Character("character", "角色是谁、眼下想做什么；名字未定时可在成稿时补，不因缺名字跳过角色动机"),
    Personality("personality", "角色的个性与说话方式；已有清晰线索时不再重复问"),
    Player("player", "玩家扮演谁、与角色的初始关系；明确不限定玩家身份也算已定"),
    World("world", "故事发生在哪里、哪些世界设定会影响玩法"),
    Opening("opening", "玩家从哪件事或哪一幕切入；多个开场只在用户需要时补"),
    NumericState("numeric_state", "核心设定谈清后，若用户还没表态，问要不要加会随剧情变化的数值；可跳过，默认不加"),
}

/** 一项设定怎样被用户定下，以及能在用户发言里找到的依据。 */
internal data class InterviewDecision(val status: String, val quote: String, val includeState: Boolean = false)

/** 跟踪问答是否就绪；草稿中有文字不等于这项已谈清楚。 */
class CardInterviewPlan private constructor(
    private val decisions: Map<CardInterviewTopic, InterviewDecision>,
    private val reviewedAnswers: List<ChatMessage>?,
) {
    constructor() : this(emptyMap(), null)

    val canGenerate: Boolean get() = reviewedAnswers != null

    internal val includesState: Boolean get() = decisions[CardInterviewTopic.NumericState]?.includeState == true

    fun isResolved(topic: CardInterviewTopic): Boolean = topic in decisions

    /** 用户发来新要求时撤销上一次摘要的就绪状态，等这轮重新判断。 */
    internal fun reopen() = CardInterviewPlan(decisions, null)

    /** 只承认用户提到或明确交给 AI 的内容，不能用助手自己的文案作依据。 */
    internal fun update(raw: JsonObject?, conversation: List<ChatMessage>, hasProposedState: Boolean): CardInterviewPlan {
        val topics = raw?.get("topics") as? JsonObject ?: return reopen()
        val answers = conversation.filter { it.role == ChatRole.User }
        val userMessages = answers.map { it.content }
        val latest = userMessages.lastOrNull().orEmpty()
        val candidates = CardInterviewTopic.entries.mapNotNull { topic ->
            val change = topics[topic.key] as? JsonObject
                ?: return@mapNotNull decisions[topic]?.let { topic to it }
            val status = change.text("status") ?: return@mapNotNull null
            if (status !in setOf("given", "delegated")) return@mapNotNull null
            val quote = change.text("quote")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (userMessages.none { quote in it }) return@mapNotNull null
            val stateChoice = change.text("choice")
            if (topic == CardInterviewTopic.NumericState && stateChoice !in setOf("include", "omit")) return@mapNotNull null
            val includeState = topic == CardInterviewTopic.NumericState && stateChoice == "include"
            if (includeState && status != "given") return@mapNotNull null
            topic to InterviewDecision(status, quote, includeState)
        }.toMap()
        // 同一句只回答当前一题的委托，不能被模型拿去给几项一起打勾。
        val reusedLocalDelegations = candidates.values.filter { it.status == "delegated" && !it.quote.hasOverallScope() }
            .groupingBy { it.quote }.eachCount().filter { (quote, count) -> userMessages.count { quote in it } < count }.keys
        val next = candidates.filterValues { it.status != "delegated" || it.quote !in reusedLocalDelegations }
        val direct = raw.text("direct_quote")?.takeIf { it.isNotBlank() && it in latest && it.hasOverallScope() && it.requestsDraft() }
        val stateReady = next[CardInterviewTopic.NumericState]?.includeState != true || hasProposedState
        val ready = next.size == CardInterviewTopic.entries.size && stateReady &&
            (raw.text("stage") == "summary" || (raw.text("stage") == "direct" && direct != null))
        return CardInterviewPlan(next, answers.takeIf { ready })
    }

    private fun String.hasOverallScope(): Boolean = listOf("剩下", "其余", "其他", "都", "全部", "全权", "一并", "不用问", "rest", "all", "everything").any {
        contains(it, ignoreCase = true)
    }

    private fun String.requestsDraft(): Boolean = listOf("生成", "建卡", "制作", "直接做", "开始做", "generate", "create").any {
        contains(it, ignoreCase = true)
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
