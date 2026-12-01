package com.mirage.engine.card

import com.mirage.engine.state.FieldDisplay
import com.mirage.engine.state.FieldPresentation
import com.mirage.engine.state.StateValue
import com.mirage.engine.state.StateValueJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull

/**
 * 状态栏里的一项，编辑界面上看到的样子。
 *
 * 把「卡里怎么存」和「界面上怎么改」隔开：界面只管这一组值，
 * 存回卡里时分成两处写 —— 开局值写进卡原本放初值的地方，
 * 其余几项写进我们自己的那块元信息，不去动卡原来的数据。
 *
 * @property path 这一项的键，分组用斜杠隔开。它同时是这一项的身份，改名等于换一项。
 * @property initial 开局时这一项是多少。
 * @property display 在状态栏上画成什么样。
 * @property min 允许的最小值。null 表示不限制。只对数字项有意义。
 * @property max 允许的最大值。画进度条时它也是满格的值。
 * @property icon 状态栏上这一项前面的图标代号。null 表示不放图标。
 */
data class EditableStateField(
    val path: String,
    val initial: StateValue,
    val display: FieldDisplay,
    val min: Double? = null,
    val max: Double? = null,
    val icon: String? = null,
)

/**
 * ============================================================================
 * CardStateEditor —— 改卡里那份状态栏字段清单
 * ============================================================================
 *
 * ## 改动分两处落盘，这是刻意的
 *
 * **开局值**写回卡原本放初值的那个地方 —— 它本来就该在那儿，别的工具读这张卡
 * 也要能读到。
 *
 * **最小值、最大值、画成什么样、用哪个图标**写进我们自己的那一小块元信息里
 * （初值那段 JSON 的 `$meta.mirage`）。这几样是我们这边的概念，
 * 写进卡的正常字段里等于往别人的数据里掺私货，这张卡拿到别处就变样了。
 *
 * 带 `$` 前缀的键本来就是元信息，读初值时会整个跳过，所以放在那里既不会被
 * 当成状态项，也能跟着卡一起走。
 *
 * ## 为什么用户填的上下限可以直接生效，而猜出来的不行
 *
 * 我们从不根据卡里的内容去猜某一项的上下限 —— 猜错会把本来正常的卡夹死。
 * 但这里的数字是**用户自己在界面上填的**，那是明确的意思表示，不是推测。
 * 两者性质不同，所以这里填了就直接拿去用。
 *
 * ## 没有初值段的卡改不了字段
 *
 * 卡里没有那段初值 JSON 时，这里一律返回 null（界面显示「这张卡没有状态栏」）。
 * 从零给一张纯聊天卡造一个状态栏，要决定建在哪一条、怎么标记、和卡作者的
 * 写法怎么对齐，是另一件事，不在这里顺手做。
 */
object CardStateEditor {

    private val json = Json { isLenient = true; ignoreUnknownKeys = true }
    private val output = Json { prettyPrint = true }

    /** 元信息键的前缀。带这个前缀的不是状态项。 */
    private const val META_PREFIX = "$"

    /** 卡里那块元信息的键名。 */
    private const val META_KEY = "\$meta"

    /** 元信息里属于我们的那一格。只动这一格，旁边别人的东西不碰。 */
    private const val OURS = "mirage"

    /** 我们那一格里装字段设置的键。 */
    private const val FIELDS = "fields"

    /** 作者标记初值条目时常用的记号。和读初值时认的是同一个。 */
    private const val MARKER = "initvar"

    /**
     * 读出这张卡的状态栏字段，供编辑界面使用。
     *
     * 没有状态栏时返回 null。
     */
    fun read(card: CharacterCard): List<EditableStateField>? {
        val init = CardStateInitializer.extract(card) ?: return null
        val ours = ourMeta(init.metadata)

        return init.values.map { (path, value) ->
            val saved = ours[path] as? JsonObject
            EditableStateField(
                path = path,
                initial = value,
                // 没存过显示形态就按值本身的样子推一个，和状态栏上看到的一致
                display = saved?.get("display")?.let { displayOf(it) }
                    ?: defaultDisplay(value),
                min = saved?.get("min")?.numberOrNull(),
                max = saved?.get("max")?.numberOrNull(),
                icon = (saved?.get("icon") as? JsonPrimitive)?.takeIf { it.isString }?.content,
            )
        }
    }

    /**
     * 读出用户在编辑页定过的显示方式。
     *
     * 给状态栏用：没定过的项仍然按命名去猜，定过的以这里为准。
     * 没定过任何一项时返回空表。
     */
    fun savedPresentations(card: CharacterCard): Map<String, FieldPresentation> {
        val init = CardStateInitializer.extract(card) ?: return emptyMap()
        val ours = ourMeta(init.metadata)

        return ours.mapNotNull { (path, element) ->
            val saved = element as? JsonObject ?: return@mapNotNull null
            // 这一项已经不在卡里了就跳过 —— 删字段时元信息可能还留着
            if (path !in init.values) return@mapNotNull null
            val display = saved["display"]?.let { displayOf(it) } ?: return@mapNotNull null
            path to FieldPresentation(
                display = display,
                maxValue = saved["max"]?.numberOrNull(),
                icon = (saved["icon"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
            )
        }.toMap()
    }

    /**
     * 把改好的字段清单写回卡原文，返回新的卡原文文本。
     *
     * 写不回去时返回 null：卡里没有初值段、或者原文读不出来。
     *
     * **以原文为底改**，不是照着字段清单重新生成一份：初值那段 JSON 里可能有
     * 我们不认识的东西（别家框架的开关、作者自己加的备注），重新生成等于把它们删光。
     */
    fun apply(card: CharacterCard, fields: List<EditableStateField>): String? {
        val root = card.raw
        val hasDataWrapper = root["data"] is JsonObject
        val body = (root["data"] as? JsonObject) ?: root

        val book = body["character_book"] as? JsonObject ?: return null
        val entries = book["entries"] as? JsonArray ?: return null
        val targetIndex = locateInitEntry(entries) ?: return null
        val entry = entries[targetIndex] as? JsonObject ?: return null
        val original = parseContent((entry["content"] as? JsonPrimitive)?.content) ?: return null

        val rebuilt = rebuild(original, fields)

        // 一层层套回去。每一层都以原来那份为底，只替换我们动过的那个键
        val newEntry = buildJsonObject {
            entry.forEach { (key, value) -> put(key, value) }
            put("content", JsonPrimitive(output.encodeToString(JsonObject.serializer(), rebuilt)))
        }
        val newEntries = buildJsonArray {
            entries.forEachIndexed { index, element ->
                add(if (index == targetIndex) newEntry else element)
            }
        }
        val newBook = buildJsonObject {
            book.forEach { (key, value) -> put(key, value) }
            put("entries", newEntries)
        }
        val newBody = buildJsonObject {
            body.forEach { (key, value) -> put(key, value) }
            put("character_book", newBook)
        }

        val newRoot = if (!hasDataWrapper) {
            newBody
        } else {
            buildJsonObject {
                root.forEach { (key, value) -> put(key, value) }
                put("data", newBody)
            }
        }
        return CardEditor.encode(newRoot)
    }

    /**
     * 找出哪一条是初值段。
     *
     * 🔴 **这里的规则必须和读初值时的规则一字不差**，否则会出现
     * 「读的是这一条、写的是另一条」—— 改动看着保存成功了，实际一点效果没有。
     * 有一组用例专门盯着这件事。
     *
     * 不能拿读初值时记下的那个下标来用：那个下标是在「能认出来的条目」里数的，
     * 而原文数组里可能混着非对象元素，两边会对不上。所以这里直接在原文数组上重新找一遍。
     */
    private fun locateInitEntry(entries: JsonArray): Int? {
        // 先找作者打过记号的
        entries.forEachIndexed { index, element ->
            val obj = element as? JsonObject ?: return@forEachIndexed
            val comment = (obj["comment"] as? JsonPrimitive)?.content
                ?: (obj["name"] as? JsonPrimitive)?.content.orEmpty()
            if (comment.contains(MARKER, ignoreCase = true) &&
                parseContent((obj["content"] as? JsonPrimitive)?.content) != null
            ) {
                return index
            }
        }

        // 没记号就退一步：第一条整体是个对象、而且拆得出项的
        entries.forEachIndexed { index, element ->
            val obj = element as? JsonObject ?: return@forEachIndexed
            val parsed = parseContent((obj["content"] as? JsonPrimitive)?.content)
                ?: return@forEachIndexed
            if (hasAnyField(parsed)) return index
        }
        return null
    }

    /** 这段 JSON 里有没有至少一项状态值。空的、或者只有元信息的不算。 */
    private fun hasAnyField(obj: JsonObject): Boolean = obj.any { (key, value) ->
        if (key.startsWith(META_PREFIX)) {
            false
        } else if (value is JsonObject) {
            hasAnyField(value)
        } else {
            StateValueJson.decode(value) != null
        }
    }

    private fun parseContent(content: String?): JsonObject? {
        val trimmed = content?.trim() ?: return null
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
        return try {
            json.parseToJsonElement(trimmed) as? JsonObject
        } catch (failure: Exception) {
            null
        }
    }

    /**
     * 按新的字段清单重建那段初值 JSON。
     *
     * 做三件事：清单里没有的项删掉、还在的项用新的开局值、清单里新增的项补进去。
     * 带 `$` 前缀的元信息原样留着，我们自己那一格单独重写。
     */
    private fun rebuild(original: JsonObject, fields: List<EditableStateField>): JsonObject {
        val byPath = fields.associateBy { it.path }
        val pruned = prune(original, prefix = "", keep = byPath)

        // 原来没有的路径补进去。按路径逐层下钻，缺哪层建哪层
        var result = pruned
        fields.forEach { field ->
            if (!contains(original, field.path)) {
                result = insert(result, field.path.split('/'), field.initial)
            }
        }

        return buildJsonObject {
            result.forEach { (key, value) -> if (key != META_KEY) put(key, value) }
            put(META_KEY, writeMeta(original[META_KEY] as? JsonObject, fields))
        }
    }

    /** 把不在清单里的项删掉，还在的换成新的开局值。 */
    private fun prune(
        obj: JsonObject,
        prefix: String,
        keep: Map<String, EditableStateField>,
    ): JsonObject = buildJsonObject {
        for ((key, value) in obj) {
            // 元信息不是状态项，原样留着
            if (key.startsWith(META_PREFIX)) {
                put(key, value)
                continue
            }

            val path = if (prefix.isEmpty()) key else "$prefix/$key"

            if (value is JsonObject) {
                val child = prune(value, path, keep)
                // 里面的项被删光了就把这一组也去掉 —— 留一个空组没有任何用处，
                // 读初值时它本来也会被跳过
                if (child.any { !it.key.startsWith(META_PREFIX) }) put(key, child)
                continue
            }

            val field = keep[path] ?: continue
            StateValueJson.encode(field.initial)?.let { put(key, it) }
        }
    }

    /** 这段 JSON 里有没有这条路径。 */
    private fun contains(obj: JsonObject, path: String): Boolean {
        var current: JsonObject = obj
        val segments = path.split('/')
        segments.forEachIndexed { index, segment ->
            val child = current[segment] ?: return false
            if (index == segments.lastIndex) return child !is JsonObject
            current = child as? JsonObject ?: return false
        }
        return false
    }

    /** 把一项插到指定路径上，缺的分组顺手建出来。 */
    private fun insert(obj: JsonObject, segments: List<String>, value: StateValue): JsonObject {
        val head = segments.first()
        return buildJsonObject {
            obj.forEach { (key, existing) -> if (key != head) put(key, existing) }
            if (segments.size == 1) {
                StateValueJson.encode(value)?.let { put(head, it) }
            } else {
                val child = obj[head] as? JsonObject ?: JsonObject(emptyMap())
                put(head, insert(child, segments.drop(1), value))
            }
        }
    }

    /**
     * 写我们自己那一格元信息。
     *
     * 旁边别人的东西原样留着 —— 那一块里可能有卡作者或别家框架写的开关，
     * 我们既不认识也不该动。
     */
    private fun writeMeta(existing: JsonObject?, fields: List<EditableStateField>): JsonObject {
        val ourFields = buildJsonObject {
            fields.forEach { field ->
                put(
                    field.path,
                    buildJsonObject {
                        put("display", JsonPrimitive(field.display.name.lowercase()))
                        field.min?.let { put("min", JsonPrimitive(it)) }
                        field.max?.let { put("max", JsonPrimitive(it)) }
                        field.icon?.let { put("icon", JsonPrimitive(it)) }
                    },
                )
            }
        }

        return buildJsonObject {
            existing?.forEach { (key, value) -> if (key != OURS) put(key, value) }
            put(OURS, buildJsonObject { put(FIELDS, ourFields) })
        }
    }

    /** 取元信息里属于我们那一格的字段设置。没有就是空的。 */
    private fun ourMeta(metadata: JsonObject?): JsonObject =
        ((metadata?.get(OURS) as? JsonObject)?.get(FIELDS) as? JsonObject) ?: JsonObject(emptyMap())

    /** 没存过显示形态时，按值本身的样子给一个。 */
    private fun defaultDisplay(value: StateValue): FieldDisplay = when (value) {
        is StateValue.BoolValue -> FieldDisplay.Toggle
        is StateValue.ArrayValue -> FieldDisplay.Tags
        is StateValue.IntValue, is StateValue.DoubleValue -> FieldDisplay.Number
        else -> FieldDisplay.Text
    }

    private fun displayOf(element: JsonElement): FieldDisplay? {
        val name = (element as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        return FieldDisplay.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }

    private fun JsonElement.numberOrNull(): Double? = (this as? JsonPrimitive)?.doubleOrNull
}
