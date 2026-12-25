package com.mirage.engine.store

import com.mirage.engine.history.StoredMessage
import com.mirage.engine.state.StateEvent
import com.mirage.engine.summary.StoryVolume

/**
 * 一局游戏的存档。
 *
 * 只存三样东西：用的哪张卡（整段原文）、聊到哪一条了、什么时候玩的。
 *
 * **刻意不存状态栏的字段清单和开局数值。**
 * 这两样都是从卡原文里机械推导出来的，推导过程是纯算、结果固定，
 * 加载时重新算一遍就行。存一份反而多一个会和卡不一致的地方 ——
 * 比如以后改进了推导逻辑，存下来的旧清单就成了错的。
 *
 * @property cardJson 角色卡原文。为 null 表示这一局没导卡（用内置占位数值跑）。
 * @property headMessageId 这一局聊到哪一条了。从它往上回溯就是当前这条线。
 */
data class SessionRecord(
    val id: Long,
    val title: String,
    val cardJson: String?,
    val headMessageId: Long?,
    val updatedAt: Long,
    /** 这一局是从卡库里哪张卡开出来的。为 null 表示老存档，只能按标题找。 */
    val cardId: Long? = null,
    /**
     * 这一局的卡原文对应卡库里的第几版。
     *
     * 和卡库当前版本不一致就说明「卡改过、这一局还没跟上」——
     * 那正是「同步角色卡」要处理的状态。
     */
    val cardRevision: Long? = null,
    val storyResourcesJson: String? = null,
)

/**
 * 存档列表里的一条。
 *
 * 刻意不带卡原文：一张卡动辄几十 KB，而列表只需要显示名字、时间和条数。
 * 列表里把每张卡都读出来，存档一多就是几百 KB 的无谓读取。
 */
data class SessionSummary(
    val id: Long,
    val title: String,
    val updatedAt: Long,
    val messageCount: Int,
    /**
     * 最后一条回复的开头一小段，给故事页大卡片当预览。
     *
     * 只取开头：卡片上那一行本来就放不下完整一段，取全了也是白白多读一列。
     */
    val preview: String? = null,
)

/**
 * 存下来的一份结算回执。
 *
 * @property messageId 这份回执属于哪条回复。按消息挂而不是按轮次挂 ——
 *   切换版本时轮次编号会对不上，消息编号永远唯一。
 * @property usageTotalTokens 这次结算额外花掉的量。它是用户看不见的调用，
 *   更要如实记下来。
 */
data class StoredReceipt(
    val messageId: Long,
    val turn: Int,
    val status: String,
    val summary: String?,
    val changesJson: String,
    val failuresJson: String,
    val usageTotalTokens: Int?,
    val usageCost: Double?,
    val attempt: Int,
    val createdAt: Long,
)

/**
 * 卡库里的一张角色卡。
 *
 * 卡原文整段存着，不拆成字段 —— 拆了之后每读一次要拼回去，
 * 而我们从不做「按某个字段查卡」这种查询，用户只会整卡导入、整卡使用。
 *
 * @property lastUsedAt 最后一次用它开局的时间。列表按它排，最近用过的在前。
 * @property revision 改一次加一。**用来判断某一局用的是不是这张卡的旧版本** ——
 *   比时间戳可靠：同一毫秒内改两次时间可能相同，而版本号一定不同。
 */
data class StoredCard(
    val id: Long,
    val name: String,
    val rawJson: String,
    val importedAt: Long,
    val lastUsedAt: Long,
    val revision: Long = 1,
)

/**
 * 存下来的一卷剧情摘要。
 *
 * @property id 数据库行号。几卷合并成一卷之后，要按它把被合并的那几卷删掉。
 */
data class StoredVolume(
    val id: Long,
    val volume: StoryVolume,
    val createdAt: Long,
)

/**
 * 存档的读写入口。
 *
 * 所有碰数据库的操作都从这里走。界面和引擎都只认这个接口，
 * 不知道底下是 Room 还是别的东西 —— 将来换实现（比如给 iOS 写一份）
 * 上面两层一行都不用改。
 *
 * 方法都是挂起函数：数据库读写不能在主线程做，挂起函数让调用方
 * 没法「忘记切线程」—— 它必须在协程里调用。
 */
interface ChatStore {

    /** 新建一局，返回它的编号。 */
    suspend fun createSession(title: String, cardJson: String?, createdAt: Long, storyResourcesJson: String? = null): Long

    /** 读最近玩过的那一局。没有任何存档时返回 null。 */
    suspend fun loadLatestSession(): SessionRecord?

    /**
     * 换掉这一局用的卡原文。
     *
     * 改卡时用。**只动卡这一列**，对话、数值、回执都不碰 ——
     * 改几个字就把正在玩的进度清掉，没人受得了。
     */
    suspend fun updateSessionCard(sessionId: Long, cardJson: String, updatedAt: Long)

    /** 修改这一局的标题，不改时间与剧情内容。 */
    suspend fun renameSession(sessionId: Long, title: String)

    /** 读某一局。切换存档时用。 */
    suspend fun loadSession(sessionId: Long): SessionRecord?

    /** 列出全部存档，最近玩过的排在前面。 */
    suspend fun listSessions(): List<SessionSummary>

    /** 更新最新条的messageId，记下这一局聊到哪一条了。 */
    suspend fun updateHead(sessionId: Long, headMessageId: Long, updatedAt: Long)

    /**
     * 追加一条消息，返回它的messageId。
     *
     * @param parentId 上一条是谁。为 null 表示这是这一局的第一条。
     */
    suspend fun appendMessage(
        sessionId: Long,
        parentId: Long?,
        fromUser: Boolean,
        text: String,
        turn: Int?,
        createdAt: Long,
    ): Long

    /**
     * 改掉一条消息的文字。
     *
     * 原地改，不另存一条。编辑的用意是「这句话本来就该这么说」，
     * 不是「换个说法试试」—— 后者是重新生成要做的事，那才需要留下两个版本。
     */
    suspend fun updateMessageText(messageId: Long, text: String)

    /**
     * 删掉若干条消息，连同挂在它们身上的状态变化记录。
     *
     * 变化记录必须一起删。留着的话它们会成为没有主人的记录 ——
     * 现在不影响回放（回放只认当前这条线上的消息），但以后任何
     * 「统计一共改过多少次数值」之类的功能都会把它们算进去。
     */
    suspend fun deleteMessages(messageIds: List<Long>)

    /** 读这一局的所有消息（含所有分支，不只是当前这条线）。 */
    suspend fun messagesOf(sessionId: Long): List<StoredMessage>

    /** 追加状态栏的变化记录。只追加，不修改也不删除。 */
    suspend fun appendStateEvents(sessionId: Long, events: List<StateEvent>)

    /**
     * 存一份结算回执。同一条消息再结算一次就覆盖掉旧的。
     *
     * 覆盖是对的：重算的用意就是「上一次的结果不算数」，两份都留着，
     * 界面还得决定显示哪一份。
     */
    suspend fun saveReceipt(sessionId: Long, receipt: StoredReceipt)

    /** 读这一局的全部结算回执。 */
    suspend fun receiptsOf(sessionId: Long): List<StoredReceipt>

    /** 存一卷剧情摘要，返回它的行号。 */
    suspend fun saveVolume(sessionId: Long, volume: StoryVolume, createdAt: Long): Long

    /** 这一局已经压好的卷，按轮次先后。 */
    suspend fun volumesOf(sessionId: Long): List<StoredVolume>

    /**
     * 删掉指定的那几卷。
     *
     * 只在「几卷合并成一卷前情总览」时用：先存合并出来的新卷，再删掉旧的。
     * 顺序不能反 —— 先删后存的话，中间一旦失败，那几十轮剧情就彻底没了。
     */
    suspend fun deleteVolumes(volumeIds: List<Long>)

    /** 读这一局的所有变化记录。 */
    suspend fun stateEventsOf(sessionId: Long): List<StateEvent>

    /**
     * 下一条变化记录该用的顺序号。
     *
     * 顺序号要在一局内连续递增，而「当前最大值 + 1」只能由数据库来算 ——
     * 放在内存里记会在重启后从头开始，于是新记录排到了旧记录前面，回放结果就乱了。
     */
    suspend fun nextEventSequence(sessionId: Long): Long

    // ------------------------------------------------------------------
    // 卡库
    // ------------------------------------------------------------------

    /**
     * 往卡库里放一张卡，返回它的编号。
     *
     * 同名卡直接覆盖，不新增 —— 用户重复导入同一张卡多半是想「更新它」，
     * 而不是想在库里堆出三张一模一样的。
     */
    suspend fun saveCard(name: String, rawJson: String, now: Long): Long

    /** 新建卡。同名时返回 null，不改原来的卡。 */
    suspend fun insertNewCard(name: String, rawJson: String, now: Long): Long?

    /** 卡库里的全部卡，最近用过的在前。 */
    suspend fun listCards(): List<StoredCard>

    /** 某一张卡。不存在时返回 null。 */
    suspend fun loadCard(cardId: Long): StoredCard?

    /** 记一下这张卡刚被用过。列表按它排序。 */
    suspend fun touchCard(cardId: Long, now: Long)

    /** 从卡库里删掉一张卡。已经用它开出来的存档不受影响。 */
    suspend fun deleteCard(cardId: Long)

    /**
     * 改卡库里的卡内容，版本号加一。
     *
     * 版本号一变，所有用这张卡的局就都成了「落后一版」——
     * 界面据此提示可以同步。**不主动改任何存档**：什么时候跟上由用户决定。
     *
     * 名字要一起传：改卡时可能把角色名也改了，只换内容的话角色库里
     * 还挂着旧名字，和卡里写的对不上。
     */
    suspend fun updateCard(cardId: Long, name: String, rawJson: String, now: Long)

    /**
     * 把某一局的卡换成卡库里的新版本。
     *
     * 只换「这一局用哪份卡」，**不碰对话和数值变化记录** ——
     * 换卡之后那些记录照样按老样子回放，所以已经走过的数值不会重来。
     */
    suspend fun syncSessionCard(
        sessionId: Long,
        cardJson: String,
        cardId: Long?,
        cardRevision: Long?,
        updatedAt: Long,
    )

    /** 删掉这一局的全部数据。 */
    suspend fun deleteSession(sessionId: Long)
}
