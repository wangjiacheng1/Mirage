package com.mirage.engine.card

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 卡上属于我们那一格附加信息。
 *
 * 最要紧的一条:**别家写在 `extensions` 里的东西一个都不能丢**。
 * 丢了的话,用户从别处拿来的卡在我们这里改一次就回不到原样。
 */
class CardExtrasTest {

    private fun parse(text: String): CharacterCard {
        val result = CharacterCardParser.parse(text)
        assertTrue(result is CardParseResult.Success, "样例卡本身要读得出来")
        return result.card
    }

    /** 写一次再读回来,这就是用户下次打开看到的内容。 */
    private fun roundTrip(card: CharacterCard, fileName: String?): CharacterCard =
        parse(CardExtras.withAvatar(card, fileName))

    @Test
    fun 没设过头像时读出来是空() {
        assertNull(CardExtras.avatarOf(parse("""{"name":"某角色"}""")))
    }

    @Test
    fun 设了头像读得回来() {
        val card = parse("""{"name":"某角色"}""")

        val after = roundTrip(card, "avatar-123")

        assertEquals("avatar-123", CardExtras.avatarOf(after))
    }

    @Test
    fun 换一张头像会覆盖旧的() {
        val card = roundTrip(parse("""{"name":"某角色"}"""), "avatar-1")

        val after = roundTrip(card, "avatar-2")

        assertEquals("avatar-2", CardExtras.avatarOf(after))
    }

    @Test
    fun 传空就是去掉头像() {
        val card = roundTrip(parse("""{"name":"某角色"}"""), "avatar-1")

        assertNull(CardExtras.avatarOf(roundTrip(card, null)))
    }

    @Test
    fun 别家写在扩展里的东西原样留着() {
        val card = parse(
            """{"name":"某角色","extensions":{"别家":{"开关":true},"depth_prompt":{"depth":4}}}""",
        )

        val text = CardExtras.withAvatar(card, "avatar-1")

        assertTrue("别家" in text, "别家那一格不能丢,实际内容:$text")
        assertTrue("depth_prompt" in text, "别家那一格不能丢,实际内容:$text")
        assertEquals("avatar-1", CardExtras.avatarOf(parse(text)))
    }

    @Test
    fun 卡上别的字段一个都不动() {
        val card = parse("""{"name":"某角色","description":"一段设定","自定义":"留着"}""")

        val text = CardExtras.withAvatar(card, "avatar-1")
        val after = parse(text)

        assertEquals("某角色", after.name)
        assertEquals("一段设定", after.description)
        assertTrue("自定义" in text, "不认识的字段不能丢,实际内容:$text")
    }

    @Test
    fun 带data包装的卡写在里层() {
        val card = parse(
            """{"spec":"chara_card_v3","spec_version":"3.0",
               "data":{"name":"某角色","自定义":"留着"}}""",
        )

        val text = CardExtras.withAvatar(card, "avatar-1")

        assertEquals("avatar-1", CardExtras.avatarOf(parse(text)))
        assertTrue("chara_card_v3" in text)
        assertTrue("自定义" in text)
    }

    @Test
    fun 设头像不影响状态栏字段() {
        // 两块附加信息放在卡的不同地方,互相不该碰到
        val card = parse(
            """{"name":"某角色","character_book":{"entries":[
                 {"comment":"initvar","content":"{\"角色\":{\"甲\":60}}","keys":[]}]}}""",
        )

        val after = parse(CardExtras.withAvatar(card, "avatar-1"))

        assertEquals(
            mapOf("角色/甲" to com.mirage.engine.state.StateValue.IntValue(60)),
            CardStateInitializer.extract(after)?.values,
        )
    }
}
