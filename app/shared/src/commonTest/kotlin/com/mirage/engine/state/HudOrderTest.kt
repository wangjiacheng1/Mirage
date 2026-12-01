package com.mirage.engine.state

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 状态栏排列顺序。
 *
 * 这一组守的是「卡改了之后顺序不会乱」：存下来的顺序和现在的清单
 * 几乎总是对不上，处理不好会出现某一项凭空跳到最前面、或者整列重排。
 */
class HudOrderTest {

    @Test
    fun 没排过就按名字排() {
        val result = HudOrder.arrange(listOf("乙", "甲", "丙"), emptyList())

        assertEquals(listOf("丙", "乙", "甲"), result)
    }

    @Test
    fun 排过的按存的顺序() {
        val result = HudOrder.arrange(listOf("甲", "乙", "丙"), listOf("丙", "甲", "乙"))

        assertEquals(listOf("丙", "甲", "乙"), result)
    }

    @Test
    fun 存的顺序里有一项已经删掉了就跳过() {
        // 不跳过的话会在状态栏上留一个空位
        val result = HudOrder.arrange(listOf("甲", "乙"), listOf("丙", "甲", "乙"))

        assertEquals(listOf("甲", "乙"), result)
    }

    @Test
    fun 新加进来的项排在后面() {
        // 用户排过前两项，之后卡里又加了一项 —— 新项不该插到最前面去
        val result = HudOrder.arrange(listOf("甲", "乙", "丁"), listOf("乙", "甲"))

        assertEquals(listOf("乙", "甲", "丁"), result)
    }

    @Test
    fun 新加的项彼此之间按名字排() {
        // 不排的话会跟着卡里的书写顺序走，而卡一改它就整体挪位置
        val result = HudOrder.arrange(listOf("甲", "戊", "丁"), listOf("甲"))

        assertEquals(listOf("甲", "丁", "戊"), result)
    }

    @Test
    fun 排出来的长度和现在的一致() {
        // 少了会丢项，多了会多出一行不存在的内容
        val paths = listOf("甲", "乙", "丙")

        assertEquals(paths.size, HudOrder.arrange(paths, listOf("丙", "不存在的")).size)
    }

    @Test
    fun 空清单排出来还是空() {
        assertEquals(emptyList(), HudOrder.arrange(emptyList(), listOf("甲")))
    }
}
