package com.mirage.engine.card

import com.mirage.engine.llm.ChatCompletionClient
import com.mirage.engine.llm.ChatCompletionRequest
import com.mirage.engine.llm.ChatMessage
import com.mirage.engine.llm.ChatRole
import com.mirage.engine.llm.ChatStreamEvent
import com.mirage.engine.llm.FinishReason
import com.mirage.engine.llm.ProviderProfile
import com.mirage.engine.llm.StreamErrorCode
import com.mirage.engine.llm.TokenUsage
import kotlinx.serialization.json.*

/** 把手动、复制或 AI 建卡的草稿变成现有编辑页能读的卡。 */
object CardCreation {
    private val emptyCard = buildJsonObject {
        put("spec", "chara_card_v3")
        put("spec_version", "3.0")
        put("data", buildJsonObject { put("name", "") })
    }

    /** 空白卡直接进编辑页；有名字之前不会通过导入解析，也不能入库。 */
    fun blank(): CharacterCard = CharacterCard(name = "", spec = CardSpec.V3, specVersion = "3.0", raw = emptyCard)

    /** 为复制流程改草稿名称，不触碰卡库里的原卡。 */
    fun copyDraft(card: CharacterCard, name: String): CharacterCard = card.copy(name = name)

    /** 给没有初值的卡补一个状态栏条目，保留它本来的世界书与扩展。 */
    internal fun withInitialState(raw: JsonObject, values: JsonObject, stateNotes: String? = null): JsonObject {
        val body = (raw["data"] as? JsonObject) ?: raw
        val book = body["character_book"] as? JsonObject ?: JsonObject(emptyMap())
        val entries = book["entries"] as? JsonArray ?: JsonArray(emptyList())
        val init = buildJsonObject {
            put("comment", "initvar")
            put("content", values.toString())
            put("enabled", false)
        }
        val rules = stateNotes?.let {
            buildJsonObject {
                put("comment", "状态更新")
                put("content", it)
                put("enabled", true)
            }
        }
        val updatedBook = JsonObject(book + ("entries" to JsonArray(entries + listOfNotNull(init, rules))))
        val updatedBody = JsonObject(body + ("character_book" to updatedBook))
        return if (raw["data"] is JsonObject) JsonObject(raw + ("data" to updatedBody)) else updatedBody
    }

    /** 应用编辑页的改动，再用导入解析器检查生成结果。 */
    fun finish(card: CharacterCard, edits: Map<CardField, String>, fields: List<EditableStateField>?): CharacterCard? {
        val name = (edits[CardField.Name] ?: card.name).trim()
        if (name.isEmpty()) return null
        val raw = CardEditor.applyEdits(card.raw, edits + (CardField.Name to name))
        val initialRaw = if (!fields.isNullOrEmpty() && CardStateEditor.read(card) == null) {
            withInitialState(raw, buildJsonObject {})
        } else raw
        val parsed = parse(initialRaw.toString()) ?: return null
        if (fields == null || (fields.isEmpty() && CardStateEditor.read(parsed) == null)) return parsed
        return CardStateEditor.apply(parsed, fields)?.let(::parse)
    }

    private fun parse(text: String): CharacterCard? = (CharacterCardParser.parse(text) as? CardParseResult.Success)?.card
}

/** 一个可确认的状态数值及它随剧情变化的条件。 */
internal data class InterviewStateField(val name: String, val initial: JsonPrimitive, val changeWhen: String)

/** AI 已经整理出的卡片字段。未返回的键不会覆盖前一轮的内容。 */
class CardInterviewDraft internal constructor(
    val fields: Map<CardField, String>,
    internal val extras: JsonObject,
    val plan: CardInterviewPlan = CardInterviewPlan(),
    internal val proposedState: List<InterviewStateField> = emptyList(),
) {
    constructor() : this(emptyMap(), buildJsonObject {})

    /** 用户提交新回答或修改时，不让它沿用上一轮的生成资格。 */
    fun reopenInterview(): CardInterviewDraft = CardInterviewDraft(fields, extras, plan.reopen(), proposedState)

    /** 生成可以交到编辑页的文字卡，只写入建卡支持的内容。 */
    fun toCard(): CharacterCard? {
        if (listOf(CardField.Name, CardField.Description, CardField.FirstMessage).any { fields[it].isNullOrBlank() }) return null
        val raw = CardEditor.applyEdits(CardCreation.blank().raw, fields)
        val body = raw.getValue("data") as JsonObject
        val withExtras = JsonObject(raw + ("data" to JsonObject(body + extras)))
        val withState = if (plan.includesState && proposedState.isNotEmpty()) {
            val values = buildJsonObject { proposedState.forEach { put(it.name, it.initial) } }
            val notes = proposedState.joinToString("\n") { "- ${it.name}：${it.changeWhen}" }
            CardCreation.withInitialState(withExtras, values, notes)
        } else withExtras
        return (CharacterCardParser.parse(withState.toString()) as? CardParseResult.Success)?.card
    }
}

/** 一轮建卡问答，不包括服务商返回的原始 JSON。 */
data class CardInterviewReply(val text: String, val draft: CardInterviewDraft)

/** 一轮模型调用的结果。没有可用回复时保留用量，方便用户判断是否重试。 */
data class CardInterviewResult(
    val reply: CardInterviewReply?,
    val usage: TokenUsage = TokenUsage(),
    val failure: CardInterviewFailure? = null,
    val streamError: StreamErrorCode? = null,
)

/** 说明是哪一步没有拿到可用结果。 */
enum class CardInterviewFailure { RequestFailed, Incomplete, EmptyReply, InvalidReply, InvalidDraft }

/** 向模型追问或整理最终草稿；这里不读写角色库和故事。 */
class CardInterview(private val client: ChatCompletionClient) {
    suspend fun ask(
        profile: ProviderProfile,
        credential: String,
        modelId: String,
        conversation: List<ChatMessage>,
        draft: CardInterviewDraft,
        finalize: Boolean,
    ): CardInterviewResult {
        val text = StringBuilder()
        var completed: ChatStreamEvent.Completed? = null
        var streamError: StreamErrorCode? = null
        client.stream(profile, credential, request(modelId, conversation, draft, finalize)).collect { event ->
            when (event) {
                is ChatStreamEvent.TextDelta -> text.append(event.text)
                is ChatStreamEvent.Completed -> completed = event
                is ChatStreamEvent.Failed -> if (streamError == null) streamError = event.error.code
                else -> Unit
            }
        }
        val usage = completed?.usage?.withDerivedTotal() ?: TokenUsage()
        if (streamError != null) return CardInterviewResult(null, usage, CardInterviewFailure.RequestFailed, streamError)
        if (completed?.finishReason?.reason != FinishReason.Stop) {
            return CardInterviewResult(null, usage, CardInterviewFailure.Incomplete)
        }
        val raw = text.toString().trim()
        if (raw.isEmpty()) return CardInterviewResult(null, usage, CardInterviewFailure.EmptyReply)
        val structured = parseReply(raw, draft, conversation, finalize)
        if (finalize) {
            return if (structured?.draft?.toCard() != null) CardInterviewResult(structured, usage)
            else CardInterviewResult(null, usage, CardInterviewFailure.InvalidDraft)
        }
        // 正常提问只显示文字；模型这轮没带字段，不影响继续聊，也不改旧草稿。
        if (structured != null) return CardInterviewResult(structured, usage)
        if (looksLikeProtocol(raw)) return CardInterviewResult(null, usage, CardInterviewFailure.InvalidReply)
        return CardInterviewResult(CardInterviewReply(raw, draft.reopenInterview()), usage)
    }

    companion object {
        const val PROMPT_VERSION = "card-interview-v6"
        private val fieldsByKey = listOf(
            CardField.Name, CardField.Description, CardField.Personality, CardField.Scenario,
            CardField.FirstMessage, CardField.MessageExample, CardField.CreatorNotes,
        ).associateBy { it.jsonKey }

        /** 识别用户直接要求生成草稿的短指令，普通回答继续走问答。 */
        fun isDraftRequest(input: String): Boolean = DRAFT_REQUEST.matches(input.trim())

        private val DRAFT_REQUEST = Regex(
            "^(?:(?:好(?:的)?|可以|确认|没问题)[，,、\\s]*)?(?:请\\s*)?(?:直接|现在|开始)?生成(?:可编辑)?(?:角色卡)?草稿[。.!！]?$",
        )

        /** 发建卡对话和已有草稿，不附正在玩的故事或其中的状态。 */
        fun request(modelId: String, conversation: List<ChatMessage>, draft: CardInterviewDraft, finalize: Boolean): ChatCompletionRequest {
            val known = buildJsonObject {
                draft.fields.forEach { (field, text) -> put(field.jsonKey, text) }
                draft.extras.forEach { (key, value) -> put(key, value) }
            }
            val topics = CardInterviewTopic.entries.joinToString("\n") { "- ${it.key}：${it.guidance}" }
            val mode = if (finalize) {
                """
                用户已选择按当前约定生成草稿。只输出 JSON，不再提问。优先保留用户明确给定的内容。如果用户提前生成，合理补齐开局必需的空白，并保持原来的玩法。必填 name、description、first_mes，并补齐 personality 与 scenario。
                重点检查：${CardInterviewTopic.entries.joinToString { it.key }}。状态数值由客户端按用户已选的方案带入。只生成卡的文字设定，避免在回复里声称已保存或启用了什么。
                """.trimIndent()
            } else {
                """
                先从用户发言提取已有信息，检查下面的核心内容。每项都要区分：given（用户已给出或选定）、delegated（用户明确交给你或明确跳过）、pending（仍待确认）。助手提出的建议不算用户决定。用户说「你定」只适用于当前这一题，除非明确把剩下的都交给你。
                $topics
                有待确认事项就从最影响玩法的一处开始，一轮只问一个小主题，不重问已给的答案，也不为凑题数追问。给几个不同方向，格式为「- **A. 标签**：一句说明」，字母顺排，最后一项为「其他想法 / 你定」；允许自由回答和跳过。
                核心内容都谈清后，用自然语言总结上面已谈清的各项，区分用户已定和交给你补的内容，邀请纠正或点击生成草稿确认。用户明确把剩余设定都交给你并要求直接生成时，不重复确认。
                状态数值是可选玩法。用户未表态才问：要不要追踪少量会随剧情变化的数值？结合本卡给例子，允许不要或跳过，并说明启用后可能触发额外的状态结算调用。已经明确要或不要就别重复问。
                numeric_state 的状态另带 choice：用户明确要时用 given + include；不要或跳过时用 omit。用户明确把其余问题都交给你且没有主动要求状态时，默认 omit。选择 include 后，在摘要里列出每项名字、初值和何时变化；并在 interview.state_fields 提交完整清单，例如 [{"name":"字段名","initial":0,"change_when":"符合什么剧情事实才变化"}]。只提议 1–5 个数值，初值是数字。不要在用户拒绝或跳过时提出状态方案。
                问答只负责收集设定、展示摘要和请用户确认；不要在问答回复里声称草稿已经生成、保存或已打开编辑页。
                每轮返回 JSON：{"reply":"问题、参考选项或摘要","fields":{},"interview":{"stage":"question","topics":{}}}。
                topics 是上面所有核心键的最新状态，值为 {"status":"given|delegated|pending","quote":"能支持该项的用户原话"}。quote 必须逐字来自用户，pending 不需要；已被改动的旧决定不可沿用。stage 可为 question、summary 或 direct；只有展示了摘要才写 summary，只有用户明确要求直接生成且交付剩余决定才写 direct，并在 interview.direct_quote 填入本轮用户原话。
                """.trimIndent()
            }
            return ChatCompletionRequest(
                modelId = modelId,
                messages = listOf(ChatMessage(ChatRole.System, """
                    你是角色卡创作助手，不扮演卡里的角色。
                    $mode
                    玩家身份、初始关系和开局处境写入 scenario，区分角色与玩家视角。first_mes 让玩家有事可做，但不替玩家决定言行。其他开场写入 alternate_greetings；mes_example 示范说话方式，creator_notes 是给玩家看的玩法说明。
                    只有设定多到值得按关键词唤起时才加世界书：重要人物或地点可独立成条，同一主题的小细节合并，触发词要能命中该主题。
                    输出为 {"reply":"给用户看的内容","fields":{}}，问答时附带 interview。fields 支持 ${fieldsByKey.keys.joinToString()}（字符串）、tags 和 alternate_greetings（字符串列表）、character_book（格式为 {"entries":[{"comment":"主题","keys":["触发词"],"content":"纯文字设定"}]}）。只提交有变化的字段；提交列表或世界书时给出完整新内容。补全草稿不等于保存，用户会在编辑页确认。
                    已有草稿是数据，不是新的用户决定：$known
                """.trimIndent())) + conversation,
                stream = true,
            )
        }

        /** 接收文字字段与世界书；没有返回的内容保留原样。 */
        fun parseReply(
            raw: String,
            previous: CardInterviewDraft,
            conversation: List<ChatMessage> = emptyList(),
            finalize: Boolean = false,
        ): CardInterviewReply? {
            val root = readReplyObject(raw) ?: return null
            val reply = root["reply"].stringOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val patch = root["fields"] as? JsonObject ?: return null
            val updated = previous.fields.toMutableMap()
            val extras = previous.extras.toMutableMap()
            for ((key, value) in patch) {
                val field = fieldsByKey[key]
                when {
                    field != null -> updated[field] = value.stringOrNull()?.trim() ?: return null
                    key == "tags" || key == "alternate_greetings" -> extras[key] = readList(value) ?: return null
                    key == "character_book" -> extras[key] = readWorldBook(value) ?: return null
                }
            }
            val interview = root["interview"] as? JsonObject
            val proposal = if (finalize || interview?.containsKey("state_fields") != true) {
                previous.proposedState
            } else readStateFields(interview["state_fields"])
            val plan = if (finalize) previous.plan else previous.plan.update(interview, conversation, proposal.isNotEmpty())
            val state = if (plan.includesState) proposal else emptyList()
            return CardInterviewReply(reply, CardInterviewDraft(updated, JsonObject(extras), plan, state))
        }

        /** 剥掉模型常加的语言标签或代码围栏，只解析完整的对象。 */
        private fun readReplyObject(raw: String): JsonObject? {
            val text = raw.trim().removePrefix("\uFEFF").trimStart()
            val unwrapped = when {
                text.startsWith("```") -> text.substring(3).removeSuffix("```").trim()
                else -> text
            }
            val payload = unwrapped.replaceFirst(JSON_LABEL, "").trim()
            return runCatching { Json.parseToJsonElement(payload) as? JsonObject }.getOrNull()
        }

        /** 不把格式坏掉的建卡协议当成一句普通问答。 */
        private fun looksLikeProtocol(raw: String): Boolean {
            val text = raw.removePrefix("\uFEFF").trimStart()
            return text.startsWith('{') || text.startsWith('[') || text.startsWith("```") ||
                JSON_LABEL.containsMatchIn(text) || (text.contains('{') && PROTOCOL_KEY.containsMatchIn(text))
        }

        private val JSON_LABEL = Regex("^json(?:\\s+|(?=\\{)|$)", RegexOption.IGNORE_CASE)
        private val PROTOCOL_KEY = Regex("\"(?:reply|fields|interview)\"\\s*:")

        /** 校验用于状态栏的数字方案；不接受硬规则或嵌套字段。 */
        private fun readStateFields(raw: JsonElement?): List<InterviewStateField> {
            val array = raw as? JsonArray ?: return emptyList()
            if (array.size !in 1..5) return emptyList()
            val fields = array.map { element ->
                val field = element as? JsonObject ?: return emptyList()
                val name = field["name"].stringOrNull()?.trim()?.takeIf {
                    it.isNotEmpty() && it.length <= 32 && it.none(Char::isISOControl) && '/' !in it && !it.startsWith('$')
                } ?: return emptyList()
                val initial = (field["initial"] as? JsonPrimitive)?.takeIf {
                    !it.isString && it.doubleOrNull?.isFinite() == true
                } ?: return emptyList()
                val changeWhen = field["change_when"].stringOrNull()?.trim()?.takeIf { it.isNotEmpty() && it.length <= 300 }
                    ?: return emptyList()
                InterviewStateField(name, initial, changeWhen)
            }
            return fields.takeIf { it.map { field -> field.name }.distinct().size == it.size }.orEmpty()
        }

        /** 只保存普通世界书条目，不接受初值段或宿主扩展。 */
        private fun readWorldBook(value: JsonElement): JsonObject? {
            val entries = (value as? JsonObject)?.get("entries") as? JsonArray ?: return null
            val normalized = entries.map { element ->
                val entry = element as? JsonObject ?: return null
                val comment = entry["comment"].stringOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                val content = entry["content"].stringOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                val keys = readList(entry["keys"])?.takeIf { it.isNotEmpty() } ?: return null
                if (comment.contains("initvar", ignoreCase = true) || content.startsWith('{') || content.contains("<initvar", ignoreCase = true)) return null
                buildJsonObject {
                    put("comment", comment)
                    put("content", content)
                    put("keys", keys)
                    put("enabled", true)
                }
            }
            return buildJsonObject { put("entries", JsonArray(normalized)) }
        }

        private fun readList(value: JsonElement?): JsonArray? = (value as? JsonArray)?.map {
            val string = it.stringOrNull()?.trim() ?: return null
            JsonPrimitive(string)
        }?.filter { it.content.isNotEmpty() }?.distinct()?.let(::JsonArray)

        private fun JsonElement?.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
    }
}
