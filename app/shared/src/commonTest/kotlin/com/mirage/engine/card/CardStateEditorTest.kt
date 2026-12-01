package com.mirage.engine.card

import com.mirage.engine.state.FieldDisplay
import com.mirage.engine.state.FieldPresentation
import com.mirage.engine.state.StateDisplayProfile
import com.mirage.engine.state.StateValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 改状态栏字段。
 *
 * 最要紧的两条：
 * **① 卡里我们不认识的东西必须原样留着** —— 丢了它，用户从别处拿来的卡
 * 在我们这里改一次就回不到原样，而他当时察觉不到。
 * **② 读的那一条和写的那一条必须是同一条** —— 否则改动看着保存成功了，
 * 实际一点效果没有。
 */
class CardStateEditorTest {

    /** 一张带状态栏的卡。初值放在打了记号的那条设定里。 */
    private fun cardWith(
        initContent: String,
        comment: String = "initvar",
        extraEntries: String = "",
    ): CharacterCard {
        val text = """
            {
              "name": "某角色",
              "character_book": {
                "entries": [$extraEntries
                  {"comment": "$comment", "content": ${quote(initContent)}, "keys": []}
                ]
              }
            }
        """.trimIndent()
        val parsed = CharacterCardParser.parse(text)
        assertTrue(parsed is CardParseResult.Success, "样例卡本身要读得出来")
        return parsed.card
    }

    /** 把一段 JSON 文本塞进 JSON 字符串里。 */
    private fun quote(text: String): String =
        "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

    /** 改完之后重新读一遍，拿到的就是用户下次打开编辑页看到的内容。 */
    private fun reread(card: CharacterCard, fields: List<EditableStateField>): List<EditableStateField> {
        val text = CardStateEditor.apply(card, fields)
        assertNotNull(text, "应该写得回去")
        val parsed = CharacterCardParser.parse(text)
        assertTrue(parsed is CardParseResult.Success, "写回去的卡要还能读出来")
        return CardStateEditor.read(parsed.card).orEmpty()
    }

    @Test
    fun 读得出卡里的字段() {
        val card = cardWith("""{"角色":{"甲":60,"乙":"门厅"}}""")

        val fields = CardStateEditor.read(card).orEmpty()

        assertEquals(listOf("角色/甲", "角色/乙"), fields.map { it.path })
        assertEquals(StateValue.IntValue(60), fields.first().initial)
        // 没存过显示形态时按值本身的样子给：数字写数字，文字写一行字
        assertEquals(FieldDisplay.Number, fields.first().display)
        assertEquals(FieldDisplay.Text, fields.last().display)
    }

    @Test
    fun 没有状态栏的卡返回空() {
        val parsed = CharacterCardParser.parse("""{"name":"某角色"}""")
        assertTrue(parsed is CardParseResult.Success)

        assertNull(CardStateEditor.read(parsed.card))
        assertNull(CardStateEditor.apply(parsed.card, emptyList()))
    }

    @Test
    fun 改开局值() {
        val card = cardWith("""{"角色":{"甲":60}}""")
        val fields = CardStateEditor.read(card).orEmpty()

        val after = reread(card, listOf(fields.single().copy(initial = StateValue.IntValue(80))))

        assertEquals(StateValue.IntValue(80), after.single().initial)
    }

    @Test
    fun 删掉一项() {
        val card = cardWith("""{"角色":{"甲":60,"乙":"门厅"}}""")
        val fields = CardStateEditor.read(card).orEmpty()

        val after = reread(card, fields.filter { it.path != "角色/乙" })

        assertEquals(listOf("角色/甲"), after.map { it.path })
    }

    @Test
    fun 加一项() {
        val card = cardWith("""{"角色":{"甲":60}}""")
        val fields = CardStateEditor.read(card).orEmpty()

        val after = reread(
            card,
            fields + EditableStateField(
                path = "角色/丙",
                initial = StateValue.IntValue(5),
                display = FieldDisplay.Number,
            ),
        )

        assertEquals(listOf("角色/甲", "角色/丙"), after.map { it.path })
        assertEquals(StateValue.IntValue(5), after.last().initial)
    }

    @Test
    fun 加一项时缺的分组会自己建出来() {
        val card = cardWith("""{"角色":{"甲":60}}""")
        val fields = CardStateEditor.read(card).orEmpty()

        val after = reread(
            card,
            fields + EditableStateField(
                path = "新的一组/丁",
                initial = StateValue.StringValue("开着"),
                display = FieldDisplay.Text,
            ),
        )

        assertEquals(StateValue.StringValue("开着"), after.first { it.path == "新的一组/丁" }.initial)
    }

    @Test
    fun 一组里的项被删光时这一组也去掉() {
        // 留一个空组没有任何用处，读初值时它本来也会被跳过
        val card = cardWith("""{"角色":{"甲":60},"别的一组":{"乙":1}}""")
        val fields = CardStateEditor.read(card).orEmpty()

        val text = CardStateEditor.apply(card, fields.filter { it.path == "角色/甲" })

        assertNotNull(text)
        assertTrue("别的一组" !in text, "空掉的那一组不该还留在卡里，实际内容：$text")
    }

    @Test
    fun 上下限和图标存得住也读得回来() {
        val card = cardWith("""{"角色":{"甲":60}}""")
        val fields = CardStateEditor.read(card).orEmpty()

        val after = reread(
            card,
            listOf(
                fields.single().copy(
                    display = FieldDisplay.Gauge,
                    min = 0.0,
                    max = 100.0,
                    icon = "hp",
                ),
            ),
        )

        with(after.single()) {
            assertEquals(FieldDisplay.Gauge, display)
            assertEquals(0.0, min)
            assertEquals(100.0, max)
            assertEquals("hp", icon)
        }
    }

    @Test
    fun 上下限不写进卡的正常字段里() {
        // 它们是我们这边的概念。写进卡的正常数据里，这张卡拿到别处就变样了
        val card = cardWith("""{"角色":{"甲":60}}""")
        val fields = CardStateEditor.read(card).orEmpty()

        val text = CardStateEditor.apply(card, listOf(fields.single().copy(min = 0.0, max = 100.0)))

        assertNotNull(text)
        val parsed = CharacterCardParser.parse(text)
        assertTrue(parsed is CardParseResult.Success)
        // 状态栏上仍然只有原来那一项，没有多出 min/max 两项
        val values = CardStateInitializer.extract(parsed.card)?.values.orEmpty()
        assertEquals(listOf("角色/甲"), values.keys.toList())
    }

    @Test
    fun 卡里不认识的东西原样留着() {
        val card = cardWith("""{"角色":{"甲":60},"${'$'}meta":{"strictSet":true},"${'$'}别人的":1}""")
        val fields = CardStateEditor.read(card).orEmpty()

        val text = CardStateEditor.apply(card, listOf(fields.single().copy(initial = StateValue.IntValue(80))))

        assertNotNull(text)
        assertTrue("strictSet" in text, "别人写在元信息里的开关不能丢，实际内容：$text")
        assertTrue("别人的" in text, "不认识的元信息键不能丢，实际内容：$text")
    }

    @Test
    fun 卡上别的字段一个都不动() {
        val card = cardWith("""{"角色":{"甲":60}}""")
        val fields = CardStateEditor.read(card).orEmpty()

        val text = CardStateEditor.apply(card, listOf(fields.single().copy(initial = StateValue.IntValue(80))))

        assertNotNull(text)
        val parsed = CharacterCardParser.parse(text)
        assertTrue(parsed is CardParseResult.Success)
        assertEquals("某角色", parsed.card.name)
    }

    @Test
    fun 读的那一条和写的那一条是同一条() {
        // 🔴 原文数组里混着一个非对象元素。读初值时它会被滤掉，
        // 于是「读到的下标」和「原文里的下标」对不上 ——
        // 要是拿读到的下标去写，就会写到隔壁那条设定上
        val card = cardWith(
            initContent = """{"角色":{"甲":60}}""",
            extraEntries = """"这是个字符串不是条目",
                  {"comment": "别的设定", "content": "一段说明文字", "keys": []},""",
        )
        val fields = CardStateEditor.read(card).orEmpty()

        val text = CardStateEditor.apply(card, listOf(fields.single().copy(initial = StateValue.IntValue(80))))

        assertNotNull(text)
        val parsed = CharacterCardParser.parse(text)
        assertTrue(parsed is CardParseResult.Success)
        // 改动落在了初值那一条上
        assertEquals(
            StateValue.IntValue(80),
            CardStateInitializer.extract(parsed.card)?.values?.get("角色/甲"),
        )
        // 隔壁那条设定一个字没动
        assertTrue(
            parsed.card.worldBook!!.entries.any { it.content == "一段说明文字" },
            "别的设定不该被改掉",
        )
    }

    @Test
    fun 没打记号的卡也能找对那一条() {
        // 作者没写记号时，读初值认的是「第一条整体是个 JSON 对象、而且拆得出项」的，
        // 写回去必须按同一条规则找，否则会写到前面那条说明上
        val card = cardWith(
            initContent = """{"角色":{"甲":60}}""",
            comment = "没有记号",
            extraEntries = """{"comment": "说明", "content": "这不是 JSON", "keys": []},""",
        )
        val fields = CardStateEditor.read(card).orEmpty()
        assertEquals(listOf("角色/甲"), fields.map { it.path })

        val after = reread(card, listOf(fields.single().copy(initial = StateValue.IntValue(80))))

        assertEquals(StateValue.IntValue(80), after.single().initial)
    }

    @Test
    fun 带data包装的卡改在里层() {
        val text = """
            {"spec":"chara_card_v3","spec_version":"3.0",
             "data":{"name":"某角色","自定义":"留着",
               "character_book":{"entries":[
                 {"comment":"initvar","content":"{\"角色\":{\"甲\":60}}","keys":[]}]}}}
        """.trimIndent()
        val parsed = CharacterCardParser.parse(text)
        assertTrue(parsed is CardParseResult.Success)
        val fields = CardStateEditor.read(parsed.card).orEmpty()

        val after = reread(parsed.card, listOf(fields.single().copy(initial = StateValue.IntValue(80))))

        assertEquals(StateValue.IntValue(80), after.single().initial)
        // 外层的格式声明和里层的自定义字段都还在
        val rewritten = CardStateEditor.apply(parsed.card, fields)
        assertNotNull(rewritten)
        assertTrue("chara_card_v3" in rewritten)
        assertTrue("自定义" in rewritten)
    }

    @Test
    fun 改完还能当成一张正常的卡读出状态栏() {
        // 写回去的东西必须还能被读初值那一套认出来，否则改一次状态栏就没了
        val card = cardWith("""{"角色":{"甲":60,"乙":true}}""")
        val fields = CardStateEditor.read(card).orEmpty()

        val text = CardStateEditor.apply(card, fields)
        assertNotNull(text)
        val parsed = CharacterCardParser.parse(text)
        assertTrue(parsed is CardParseResult.Success)

        val init = CardStateInitializer.extract(parsed.card)
        assertNotNull(init)
        assertEquals(
            mapOf("角色/甲" to StateValue.IntValue(60), "角色/乙" to StateValue.BoolValue(true)),
            init.values,
        )
    }

    @Test
    fun 状态栏能拿到用户定过的画法和图标() {
        // 这是「设了图标状态栏要真的变」那条链路的前半截：
        // 存进卡里之后，状态栏那边要读得出来
        val card = cardWith("""{"角色":{"甲":60}}""")
        val fields = CardStateEditor.read(card).orEmpty()

        val text = CardStateEditor.apply(
            card,
            listOf(fields.single().copy(display = FieldDisplay.Gauge, max = 120.0, icon = "hp")),
        )
        assertNotNull(text)
        val parsed = CharacterCardParser.parse(text)
        assertTrue(parsed is CardParseResult.Success)

        val saved = CardStateEditor.savedPresentations(parsed.card)

        assertEquals(FieldDisplay.Gauge, saved["角色/甲"]?.display)
        // 满格值是用户填的那个固定数，不用再去别的项里找
        assertEquals(120.0, saved["角色/甲"]?.maxValue)
        assertEquals("hp", saved["角色/甲"]?.icon)
    }

    @Test
    fun 用户定过的画法盖过按命名猜的() {
        // 猜是兜底。用户点过「这一项画成进度条」之后，不该再被命名猜测改回去
        val guessed = StateDisplayProfile(
            mapOf("角色/甲" to FieldPresentation(FieldDisplay.Number)),
        )

        val merged = guessed.overriddenBy(
            mapOf("角色/甲" to FieldPresentation(FieldDisplay.Gauge, maxValue = 100.0)),
        )

        assertEquals(FieldDisplay.Gauge, merged.of("角色/甲")?.display)
    }

    @Test
    fun 删掉的那一项不会留着画法设置() {
        // 删字段时元信息里那一条可能还在，不滤掉的话状态栏会去画一项已经没有的内容
        val card = cardWith("""{"角色":{"甲":60,"乙":30}}""")
        val fields = CardStateEditor.read(card).orEmpty()

        val withIcons = fields.map { it.copy(icon = "hp") }
        val text = CardStateEditor.apply(card, withIcons.filter { it.path == "角色/甲" })
        assertNotNull(text)
        val parsed = CharacterCardParser.parse(text)
        assertTrue(parsed is CardParseResult.Success)

        assertEquals(listOf("角色/甲"), CardStateEditor.savedPresentations(parsed.card).keys.toList())
    }
}
