package com.mirage.engine.prompt

import com.mirage.engine.card.CardParseResult
import com.mirage.engine.card.CardStateInitializer
import com.mirage.engine.card.CharacterCardParser
import com.mirage.engine.llm.ChatMessage
import com.mirage.engine.llm.ChatRole
import com.mirage.engine.store.BackupReadResult
import com.mirage.engine.store.BackupService
import com.mirage.engine.store.InMemoryChatStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StoryResourcesTest {
    private val book = SharedWorldBook("b", "书", listOf(
        SharedWorldEntry("地点", "命中的公共地点", listOf("港口")),
        SharedWorldEntry("背景", "常驻的公共背景", constant = true),
        SharedWorldEntry("隐藏", "停用的公共内容", constant = true, enabled = false),
        SharedWorldEntry("别处", "不匹配的公共内容", listOf("山洞")),
    ))
    private val preset = SharedNarrativePreset("p", "写法", "独立的正文要求")
    private val binding = StoryResourceBinding(listOf("b"), "p")
    private val library = StoryResourceLibrary(listOf(book), listOf(preset), mapOf(1L to binding, 2L to binding))
    private val rawCard = """{"name":"某角色","description":"角色设定","character_book":{"entries":[
        {"comment":"initvar","content":"{\"value\":1}","enabled":false},
        {"comment":"状态更新","content":"原卡结算规则"},
        {"comment":"原卡","content":"卡自己的背景","constant":true}
    ]}}"""

    @Test
    fun 两张卡共用资源但已经开局的内容不会跟着删除或修改() {
        val restored = StoryResourceLibrary.decode(library.encode())
        val old = restored.snapshotFor(1)
        assertEquals(old, restored.snapshotFor(2))
        val edited = restored.copy(books = listOf(book.copy(name = "新名字"))).withoutPreset("p")
        assertEquals("新名字", edited.snapshotFor(1).books.single().name)
        assertEquals(StoryResourceSnapshot(), edited.withoutBook("b").snapshotFor(2))
        assertEquals(StoryResourceSnapshot(listOf(book), preset), StoryResourceSnapshot.decode(old.encodeOrNull()))
    }

    @Test
    fun 公共资源只进入正文并与原卡背景共存() {
        val card = (CharacterCardParser.parse(rawCard) as CardParseResult.Success).card
        val prompt = CardPromptAssembler.buildNarrativePrompt(
            card = card, recentTexts = listOf("去港口"), globalPreset = "通用要求", storyResources = library.snapshotFor(1).copy(books = listOf(book.copy(scanDepth = 1))),
        ).systemMessages.single().content
        assertTrue(prompt.startsWith(preset.text))
        assertTrue("卡自己的背景" in prompt)
        assertTrue("命中的公共地点" in prompt)
        assertTrue("常驻的公共背景" in prompt)
        assertEquals(emptyList(), listOf("通用要求", "原卡结算规则", "停用的公共内容", "不匹配的公共内容").filter { it in prompt })
        assertEquals("原卡结算规则", CardPromptAssembler.settlementRules(card))
        assertNotNull(CardStateInitializer.extract(card))
        assertTrue(CardPromptAssembler.buildNarrativePrompt(card, globalPreset = "通用要求").systemMessages.single().content.startsWith("通用要求"))
    }

    @Test
    fun 公共书没配置扫描深度时仍按最近4条召回() {
        val missing = listOf("很久前的港口", "一", "二", "三", "现在")
        val hit = listOf("现在", "二", "三", "港口")
        assertEquals(listOf("背景"), recallWorldEntries(book.entries.map { it.toPromptEntry() }, missing).map { it.comment })
        assertEquals(listOf("地点", "背景"), recallWorldEntries(book.entries.map { it.toPromptEntry() }, hit).map { it.comment })
        assertEquals(listOf("地点", "背景"), recallWorldEntries(book.entries.map { it.toPromptEntry() }, missing, scanDepth = 6).map { it.comment })
    }

    @Test
    fun 旧预设JSON不带后段时行为不变() {
        val old = StoryResourceSnapshot.decode("""{"preset":{"id":"p","name":"旧预设","text":"只前置"}}""")
        assertEquals("", assertNotNull(old.preset).trailingText)
        val updated = assertNotNull(old.preset).copy(trailingText = "  补充后段  ")
        val restored = assertNotNull(StoryResourceSnapshot.decode(old.copy(preset = updated).encodeOrNull()).preset)
        assertEquals("  补充后段  ", restored.trailingText)
    }

    @Test
    fun 本轮请求里的排在玩家输入后卡要求在公共预设后面() {
        val card = (CharacterCardParser.parse("""{"name":"某角色","post_history_instructions":"卡队尾要求"}""") as CardParseResult.Success).card
        val fit = assembleNarrativeRequest(
            card = card, history = listOf(ChatMessage(ChatRole.Assistant, "前面")),
            newInput = "玩家这句", recentTexts = emptyList(),
            storyResources = StoryResourceSnapshot(preset = preset.copy(text = "前置", trailingText = "公共 {{user}} 后段")),
        )
        assertEquals(listOf("前置", "前面", "玩家这句", "卡队尾要求", "公共 你 后段"), fit.messages.map { it.content })
        assertNull(fit.messages.firstOrNull { it.content.contains("[[placeholder") })
    }

    @Test
    fun 备份恢复的是本局快照不依赖资源库() = runTest {
        val source = InMemoryChatStore()
        val old = library.snapshotFor(1)
        val id = source.createSession("故事", rawCard, 1L, old.encodeOrNull())
        source.syncSessionCard(id, rawCard, 1L, 2L, 2L)
        val encoded = BackupService.encode(BackupService.export(source, 3L))
        val decoded = BackupService.decode(encoded) as BackupReadResult.Success
        assertEquals(3, decoded.document.formatVersion)
        val target = InMemoryChatStore()
        BackupService.import(target, decoded.document)
        val restored = assertNotNull(target.loadLatestSession())
        assertEquals(rawCard, restored.cardJson)
        assertEquals(old, StoryResourceSnapshot.decode(restored.storyResourcesJson))
        assertFalse(restored.storyResourcesJson.isNullOrBlank())
    }
}
