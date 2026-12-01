package com.mirage.engine.store

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 卡库的读写。
 *
 * 最要紧的一条是**同名覆盖**：用户重复导入同一张卡，多半是想更新它，
 * 而不是想在库里堆出三份一样的。而覆盖时**编号必须保持不变** ——
 * 编号变了，正用着这张卡的界面就对不上了。
 */
class CardLibraryTest {

    @Test
    fun 存进去再读出来() = runTest {
        val store = InMemoryChatStore()

        val id = store.saveCard(name = "某角色", rawJson = """{"name":"某角色"}""", now = 100)
        val loaded = store.loadCard(id)!!

        assertEquals("某角色", loaded.name)
        assertEquals("""{"name":"某角色"}""", loaded.rawJson)
        assertEquals(100, loaded.importedAt)
        assertEquals(100, loaded.lastUsedAt)
    }

    @Test
    fun 同名再存一次是覆盖不是新增() = runTest {
        val store = InMemoryChatStore()

        store.saveCard("某角色", """{"v":1}""", now = 100)
        store.saveCard("某角色", """{"v":2}""", now = 200)

        val all = store.listCards()
        assertEquals(1, all.size)
        assertEquals("""{"v":2}""", all.single().rawJson)
    }

    @Test
    fun 覆盖时编号不变() = runTest {
        // 编号换了的话，正用着这张卡的界面会突然找不到它
        val store = InMemoryChatStore()

        val first = store.saveCard("某角色", """{"v":1}""", now = 100)
        val second = store.saveCard("某角色", """{"v":2}""", now = 200)

        assertEquals(first, second)
    }

    @Test
    fun 覆盖时保留最早那次导入的时间() = runTest {
        // 「这张卡什么时候来的」说的是第一次，不是最后一次改它
        val store = InMemoryChatStore()

        val id = store.saveCard("某角色", """{"v":1}""", now = 100)
        store.saveCard("某角色", """{"v":2}""", now = 500)

        assertEquals(100, store.loadCard(id)!!.importedAt)
        assertEquals(500, store.loadCard(id)!!.lastUsedAt)
    }

    @Test
    fun 不同名就是两张卡() = runTest {
        val store = InMemoryChatStore()

        store.saveCard("甲", """{"v":1}""", now = 100)
        store.saveCard("乙", """{"v":2}""", now = 200)

        assertEquals(2, store.listCards().size)
    }

    @Test
    fun 列表按最近用过的排在前面() = runTest {
        val store = InMemoryChatStore()

        store.saveCard("先导入的", "{}", now = 100)
        val later = store.saveCard("后导入的", "{}", now = 200)
        // 把先导入的那张用一下，它就该排到前面
        val earlier = store.listCards().first { it.name == "先导入的" }.id
        store.touchCard(earlier, now = 300)

        val names = store.listCards().map { it.name }
        assertEquals(listOf("先导入的", "后导入的"), names)
        // 后导入那张没动过，时间还是原来的
        assertEquals(200, store.loadCard(later)!!.lastUsedAt)
    }

    @Test
    fun 删掉之后读不到了() = runTest {
        val store = InMemoryChatStore()

        val id = store.saveCard("某角色", "{}", now = 100)
        store.deleteCard(id)

        assertNull(store.loadCard(id))
        assertEquals(emptyList(), store.listCards())
    }

    @Test
    fun 删卡不影响已经用它开出来的存档() = runTest {
        // 存档各自带着自己的卡原文，不依赖卡库 ——
        // 删掉卡之后那一局照样能打开，否则删卡等于毁档
        val store = InMemoryChatStore()
        val cardId = store.saveCard("某角色", """{"name":"某角色"}""", now = 100)
        val sessionId = store.createSession("某一局", """{"name":"某角色"}""", createdAt = 100)

        store.deleteCard(cardId)

        assertEquals("""{"name":"某角色"}""", store.loadSession(sessionId)!!.cardJson)
    }

    @Test
    fun 空库返回空列表而不是报错() = runTest {
        assertEquals(emptyList(), InMemoryChatStore().listCards())
    }

    @Test
    fun 新导入的卡从第一版算起() = runTest {
        val store = InMemoryChatStore()

        val id = store.saveCard("某角色", """{"v":1}""", now = 100)

        assertEquals(1, store.loadCard(id)!!.revision)
    }

    @Test
    fun 改卡内容版本号加一() = runTest {
        val store = InMemoryChatStore()
        val id = store.saveCard("某角色", """{"v":1}""", now = 100)

        store.updateCard(id, "某角色", """{"v":2}""", now = 200)

        val loaded = store.loadCard(id)!!
        assertEquals(2, loaded.revision)
        assertEquals("""{"v":2}""", loaded.rawJson)
    }

    @Test
    fun 改两次就是第二版() = runTest {
        val store = InMemoryChatStore()
        val id = store.saveCard("某角色", """{"v":1}""", now = 100)

        store.updateCard(id, "某角色", """{"v":2}""", now = 200)
        store.updateCard(id, "某角色", """{"v":3}""", now = 300)

        assertEquals(3, store.loadCard(id)!!.revision)
    }

    @Test
    fun 改了角色名库里的名字跟着变() = runTest {
        // 名字不跟着改的话，角色页上还挂着旧名字，和卡里写的对不上
        val store = InMemoryChatStore()
        val id = store.saveCard("旧名字", """{"name":"旧名字"}""", now = 100)

        store.updateCard(id, "新名字", """{"name":"新名字"}""", now = 200)

        assertEquals("新名字", store.loadCard(id)!!.name)
        assertEquals(1, store.listCards().size)
    }

    @Test
    fun 重新导入同一张卡不改版本号() = runTest {
        // 重新导入只是把同一份内容再放一次，不是「改了卡」。
        // 版本号要是被重置，所有用它的局都会以为已经同步过，同步入口就再也不出现了
        val store = InMemoryChatStore()
        store.saveCard("某角色", """{"v":1}""", now = 100)
        val id = store.listCards().single().id
        store.updateCard(id, "某角色", """{"v":2}""", now = 200)

        store.saveCard("某角色", """{"v":2}""", now = 300)

        assertEquals(2, store.loadCard(id)!!.revision)
    }

    @Test
    fun 同步之后存档记住用的是第几版() = runTest {
        // 同步把卡库那一版抄进这一局，同时记下版本号 ——
        // 之后判断「还落不落后」全靠它
        val store = InMemoryChatStore()
        val cardId = store.saveCard("某角色", """{"v":1}""", now = 100)
        val sessionId = store.createSession("某角色", """{"v":1}""", createdAt = 100)
        store.updateCard(cardId, "某角色", """{"v":2}""", now = 200)
        val latest = store.loadCard(cardId)!!

        store.syncSessionCard(
            sessionId = sessionId,
            cardJson = latest.rawJson,
            cardId = cardId,
            cardRevision = latest.revision,
            updatedAt = 300,
        )

        val session = store.loadSession(sessionId)!!
        assertEquals("""{"v":2}""", session.cardJson)
        assertEquals(cardId, session.cardId)
        assertEquals(2, session.cardRevision)
        assertEquals(300, session.updatedAt)
    }
}

/**
 * 把「存档里有卡、卡库里没有」的那些卡补进卡库。
 *
 * 卡库比存档晚出现，所以两种情况会让它们对不上：
 * 从老版本升上来（那时没有卡库），以及导入备份（备份里只有存档）。
 * 两种的表现都是「聊天记录还在、角色页是空的」，看起来像卡丢了。
 *
 * 这里测的是**补卡这件事本身的规则**。界面侧的实现在 `ChatViewModel.backfillCardLibrary`，
 * 走的是同一套：遍历存档 → 卡库里没有同名的 → 用存档里那份卡原文补进去。
 */
class CardBackfillTest {

    /** 和界面侧那份实现同样的规则，照着跑一遍。 */
    private suspend fun backfill(store: ChatStore) {
        val library = store.listCards()
        val byId = library.associateBy { it.id }.toMutableMap()
        val byName = library.associateBy { it.name }.toMutableMap()

        store.listSessions().forEach { summary ->
            val session = store.loadSession(summary.id) ?: return@forEach
            if (session.cardId != null && byId.containsKey(session.cardId)) return@forEach
            val json = session.cardJson?.takeIf { it.isNotBlank() } ?: return@forEach

            val card = byName[session.title]
                ?: store.saveCard(session.title, json, session.updatedAt)
                    .let { store.loadCard(it) }
                ?: return@forEach
            byName[card.name] = card
            byId[card.id] = card

            val revision = if (json == card.rawJson) card.revision else 0L
            store.syncSessionCard(
                sessionId = summary.id,
                cardJson = json,
                cardId = card.id,
                cardRevision = revision,
                updatedAt = session.updatedAt,
            )
        }
    }

    @Test
    fun 老存档里的卡会被补进卡库() = runTest {
        // 升级上来的样子：有存档、有卡原文，但卡库是空的
        val store = InMemoryChatStore()
        store.createSession("某角色", """{"name":"某角色"}""", createdAt = 100)
        assertEquals(emptyList(), store.listCards())

        backfill(store)

        val card = store.listCards().single()
        assertEquals("某角色", card.name)
        assertEquals("""{"name":"某角色"}""", card.rawJson)
        // 导入时间取那一局最后活动的时间
        assertEquals(100, card.importedAt)
    }

    @Test
    fun 同一张卡开过几局也只补一份() = runTest {
        val store = InMemoryChatStore()
        store.createSession("某角色", """{"name":"某角色"}""", createdAt = 100)
        store.createSession("某角色", """{"name":"某角色"}""", createdAt = 200)

        backfill(store)

        assertEquals(1, store.listCards().size)
    }

    @Test
    fun 同一张卡开过几局时后面那局不会把库里内容改回旧的() = runTest {
        // 两局用同一张卡，但各自存着不同时期的快照。
        // 补第一局时卡进了库；补第二局时如果看不见刚进库那张，
        // 会按同名再存一次，把库里的内容覆盖成第二局那份
        val store = InMemoryChatStore()
        store.createSession("某角色", """{"name":"某角色","v":"新的"}""", createdAt = 200)
        store.createSession("某角色", """{"name":"某角色","v":"旧的"}""", createdAt = 100)

        backfill(store)

        val card = store.listCards().single()
        // 先被补进去的那份说了算，后面那局只是认领它，不覆盖内容
        assertEquals("""{"name":"某角色","v":"新的"}""", card.rawJson)
    }

    @Test
    fun 没有卡的存档不会补出一张空卡() = runTest {
        // 没导卡就开的局，标题是「未命名」，卡原文为 null
        val store = InMemoryChatStore()
        store.createSession("未命名", null, createdAt = 100)

        backfill(store)

        assertEquals(emptyList(), store.listCards())
    }

    @Test
    fun 已经在卡库里的不会被存档里的旧内容盖掉() = runTest {
        // 卡库那份可能被用户改过，存档里那份是当时导入的旧版本
        val store = InMemoryChatStore()
        val id = store.saveCard("某角色", """{"v":"改过的"}""", now = 500)
        store.createSession("某角色", """{"v":"旧的"}""", createdAt = 100)

        backfill(store)

        assertEquals("""{"v":"改过的"}""", store.loadCard(id)!!.rawJson)
        assertEquals(1, store.listCards().size)
    }

    @Test
    fun 补完之后再跑一次不会重复() = runTest {
        val store = InMemoryChatStore()
        store.createSession("某角色", """{"name":"某角色"}""", createdAt = 100)

        backfill(store)
        backfill(store)

        assertEquals(1, store.listCards().size)
    }

    @Test
    fun 卡改了名字不会把旧名字那张补回来() = runTest {
        // 这一局的标题还是旧名字，而库里那张已经改名了。
        // 只按名字判断的话「库里没有同名的」成立，旧名字那张会被原样补回来，库里多出一份
        val store = InMemoryChatStore()
        val cardId = store.saveCard("旧名字", """{"name":"旧名字"}""", now = 100)
        val sessionId = store.createSession("旧名字", """{"name":"旧名字"}""", createdAt = 100)
        store.syncSessionCard(
            sessionId = sessionId,
            cardJson = """{"name":"旧名字"}""",
            cardId = cardId,
            cardRevision = 1,
            updatedAt = 100,
        )
        store.updateCard(cardId, "新名字", """{"name":"新名字"}""", now = 200)

        backfill(store)

        assertEquals(listOf("新名字"), store.listCards().map { it.name })
    }

    @Test
    fun 补卡时要把用的是哪张卡的第几版记上() = runTest {
        // 不记的话这一局永远「不知道用的哪一版」：既判断不了落没落后，
        // 而且下次改了卡名，这里又会按旧标题补出一张同样的卡来
        val store = InMemoryChatStore()
        val sessionId = store.createSession("某角色", """{"name":"某角色"}""", createdAt = 100)

        backfill(store)

        val card = store.listCards().single()
        val session = store.loadSession(sessionId)!!
        assertEquals(card.id, session.cardId)
        assertEquals(1, session.cardRevision)
        // 补卡不该把这一局顶到列表最前面
        assertEquals(100, session.updatedAt)
    }

    @Test
    fun 老存档改名之后不会补出第二张卡() = runTest {
        // 🔴 用户实测到的那条链路：覆盖安装上来的老存档没有 cardId，
        // 改卡名之后「库里没有叫旧名字的」成立 —— 旧快照又被补成一张新卡
        val store = InMemoryChatStore()
        // 老存档的样子：有卡原文，但没有 cardId / cardRevision
        store.createSession("旧名字", """{"name":"旧名字"}""", createdAt = 100)

        // 第一次刷新：把卡补进库，同时记下它是哪张卡的第几版
        backfill(store)
        val cardId = store.listCards().single().id

        // 用户改了性格，顺带改了名字
        store.updateCard(cardId, "新名字", """{"name":"新名字","性格":"改过的"}""", now = 200)
        backfill(store)

        assertEquals(listOf("新名字"), store.listCards().map { it.name })
    }

    @Test
    fun 老存档认领之后能判断出落后了() = runTest {
        // 这是用户报的第 2 条：改完卡回聊天页，本局设置该显示「角色库里这张卡改过了」
        val store = InMemoryChatStore()
        val sessionId = store.createSession("某角色", """{"name":"某角色"}""", createdAt = 100)
        backfill(store)
        val cardId = store.listCards().single().id

        store.updateCard(cardId, "某角色", """{"name":"某角色","性格":"改过的"}""", now = 200)
        backfill(store)

        val session = store.loadSession(sessionId)!!
        val latest = store.loadCard(cardId)!!
        // 这一局还停在第 1 版，库里已经是第 2 版 —— 界面据此显示「可以同步」
        assertEquals(1, session.cardRevision)
        assertEquals(2, latest.revision)
        // 而且这一局的卡原文一个字都没被动过
        assertEquals("""{"name":"某角色"}""", session.cardJson)
    }

    @Test
    fun 内容对不上库里那份时当成更早的版本() = runTest {
        // 备份导入这类情况：存档里那份卡和库里那张不一样，具体是第几版无从得知。
        // 记 0 —— 它一定比任何真实版本早，于是会被判成「落后」，让用户同步一次
        val store = InMemoryChatStore()
        store.saveCard("某角色", """{"name":"某角色","性格":"库里这份"}""", now = 100)
        val sessionId = store.createSession("某角色", """{"name":"某角色"}""", createdAt = 100)

        backfill(store)

        val session = store.loadSession(sessionId)!!
        assertEquals(0, session.cardRevision)
        // 没有补出第二张卡，认的是库里已有那张
        assertEquals(1, store.listCards().size)
    }
}
