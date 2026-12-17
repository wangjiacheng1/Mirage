package com.mirage.engine.prompt

import com.mirage.engine.card.CardParseResult
import com.mirage.engine.card.CharacterCardParser
import com.mirage.engine.card.WorldBookEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WorldBookRecallTest {
    private fun entry(
        secondaryKeys: List<String> = emptyList(),
        selective: Boolean = true,
        selectiveLogic: Int = 0,
    ) = WorldBookEntry(
        content = "正文",
        keys = listOf("主词"),
        secondaryKeys = secondaryKeys,
        selective = selective,
        selectiveLogic = selectiveLogic,
    )

    @Test
    fun 主词必须命中没开次关键词条件时次词不再额外要求() = listOf(
        "有主词有次词",
        "有主词没有次词",
        "只有次词",
    ).zip(listOf(true, true, false)).forEach { (text, expected) ->
        assertEquals(expected, WorldBookKeywordMatcher.matches(entry(listOf("次词"), selective = false), text), "句子：$text")
    }

    @Test
    fun 次关键词四种条件与DSH一致() {
        val tests = listOf(
            0 to listOf("有主词 A" to true, "有主词 B" to true, "只有主词" to false),
            1 to listOf("有主词 A B" to false, "有主词 A" to true, "只有主词" to true),
            2 to listOf("有主词 A" to false, "有主词 A B" to false, "只有主词" to true),
            3 to listOf("有主词 A B" to true, "有主词 A" to false, "只有主词" to false),
        )
        tests.forEach { (logic, cases) ->
            assertEquals(cases, cases.map { (text, _) ->
                text to WorldBookKeywordMatcher.matches(entry(listOf("A", "B"), selectiveLogic = logic), text)
            })
        }
    }

    @Test
    fun 次键只在启用了次键条件后启用() {
        val entry = entry()
        assertEquals(false, WorldBookKeywordMatcher.matches(entry(listOf("次词")), "只有主词"))
        assertEquals(true, WorldBookKeywordMatcher.matches(entry(listOf("次词")), "有主词有次词"))
        assertEquals(true, WorldBookKeywordMatcher.matches(entry.copy(selective = false), "只有主词"))
    }

    @Test
    fun 导入书按书级深度读取条目自己的覆盖() {
        val card = (CharacterCardParser.parse("""{"name":"某角色","character_book":{"scan_depth":"1","entries":[
            {"comment":"一","content":"书级深度","keys":["很早"],
              "secondary_keys":["条件"],"selective":true,"extensions":{"selective_logic":0}},
            {"comment":"二","content":"条目覆盖","keys":["很早"],"scanDepth":3}
        ]}}""") as CardParseResult.Success).card
        val book = assertNotNull(card.worldBook)
        assertEquals(1, book.scanDepth)
        assertEquals(0, book.entries[0].selectiveLogic)
        assertEquals(3, book.entries[1].scanDepth)
        val recalls = recallWorldEntries(book.entries, listOf("很早", "当前"), book.scanDepth).map { it.content }
        assertEquals(listOf("条目覆盖"), recalls)

        val legacyCard = (CharacterCardParser.parse("""{"name":"某角色","character_book":{"entries":[
            {"comment":"一","content":"只按主词","keys":["主词"],"secondary_keys":["次要"],"selective":true}
        ]}}""") as CardParseResult.Success).card
        val legacyBook = assertNotNull(legacyCard.worldBook)
        assertEquals(emptyList(), recallWorldEntries(legacyBook.entries, listOf("主词")).map { it.comment })
        assertEquals(listOf("一"), recallWorldEntries(legacyBook.entries, listOf("主词次要")).map { it.comment })
    }

    @Test
    fun 逐条历史只有前四条保持原有行为() {
        val entries = listOf("最早的词", "二", "三", "四", "五").map {
            WorldBookEntry(content = "命中", keys = listOf("港口"))
        }
        assertEquals(emptyList(), recallWorldEntries(entries, listOf("港口", "二", "三", "四", "五")).map { it.content })
        assertEquals(
            listOf("命中"),
            recallWorldEntries(listOf(WorldBookEntry(content = "命中", keys = listOf("港口"))),
                listOf("港口", "二", "三", "四")).map { it.content },
        )
        assertEquals(0, recallWorldEntries(listOf(WorldBookEntry(content = "不扫描", keys = listOf("现在"))), listOf("现在"), scanDepth = 0).size)
        val constant = WorldBookEntry(content = "常驻", constant = true, scanDepth = 0)
        assertEquals(listOf("常驻"), recallWorldEntries(listOf(constant), emptyList()).map { it.content })
    }
}
