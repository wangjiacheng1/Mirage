package com.mirage.android.page.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mirage.engine.chat.ChatTurnState
import com.mirage.engine.credential.CredentialStore
import com.mirage.engine.llm.ChatCompletionClient
import com.mirage.engine.llm.ChatCompletionRequest
import com.mirage.engine.llm.ChatMessage
import com.mirage.engine.llm.ChatRole
import com.mirage.engine.card.CardParseFailure
import com.mirage.engine.card.CardParseResult
import com.mirage.engine.card.CardStateInit
import com.mirage.engine.card.CardExtras
import com.mirage.engine.card.CardStateEditor
import com.mirage.engine.card.CardStateInitializer
import com.mirage.engine.card.CardTextSanitizer
import com.mirage.engine.history.MessageTree
import com.mirage.engine.card.CharacterCard
import kotlinx.coroutines.CancellationException
import com.mirage.engine.card.CharacterCardParser
import com.mirage.engine.card.rawJsonText
import com.mirage.engine.prompt.CardMacros
import com.mirage.engine.prompt.CardPromptAssembler
import com.mirage.engine.prompt.assembleNarrativeRequest
import com.mirage.engine.prompt.TokenBreakdown
import com.mirage.engine.prompt.TokenFit
import com.mirage.engine.prompt.TokenBudget
import com.mirage.engine.prompt.EntryPurpose
import com.mirage.engine.prompt.StoryResourceSnapshot
import com.mirage.engine.state.StateDisplayInference
import com.mirage.engine.state.FieldPresentation
import com.mirage.engine.state.StateDisplayProfile
import com.mirage.engine.llm.ProviderProfile
import com.mirage.engine.llm.StreamError
import com.mirage.engine.llm.TokenUsage
import com.mirage.engine.settlement.SettlementCoordinator
import com.mirage.engine.summary.CompactionPlan
import com.mirage.engine.summary.CompactionTrigger
import com.mirage.engine.summary.CompactionPlanner
import com.mirage.engine.summary.StoryVolume
import com.mirage.engine.summary.VolumeValidity
import com.mirage.engine.summary.SummaryCoordinator
import com.mirage.engine.summary.SummaryPromptBuilder
import com.mirage.engine.summary.TurnSlices
import com.mirage.engine.store.StoredVolume
import com.mirage.engine.settlement.SettlementPhase
import com.mirage.engine.settlement.SettlementOutcome
import com.mirage.engine.settlement.SettlementQueue
import com.mirage.engine.settlement.SettlementRecord
import com.mirage.engine.settlement.SettlementTask
import com.mirage.engine.state.SettlementReceipt
import com.mirage.engine.state.SettlementStatus
import com.mirage.engine.state.StateEventLog
import com.mirage.engine.state.StateSchema
import com.mirage.engine.state.StateStore
import com.mirage.engine.state.StateValue
import com.mirage.engine.store.ChatStore
import com.mirage.engine.store.ReceiptJson
import com.mirage.engine.store.StoredCard
import com.mirage.engine.store.StoredReceipt
import com.mirage.engine.store.SessionRecord
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.mirage.android.app.MirageContainer
import com.mirage.android.config.AppSwitches
import com.mirage.android.config.PlaceholderStateProfile
import com.mirage.android.data.SelectionStore
import com.mirage.android.data.AppSettingsRepository
import com.mirage.android.data.CardLibraryRepository
import com.mirage.android.data.StoryCatalogRepository
import com.mirage.android.data.ConfigIssue
import com.mirage.android.data.StoryResourcesRepository
import com.mirage.android.data.ImageStore

/**
 * 对话记录里的一条。
 *
 * [id] 用来在列表里稳定地标识这一条。没有它的话，新消息插入会让所有条目的
 * 位置整体平移，列表无法判断「原来看的是哪一条」，正在阅读的内容会突然跳走。
 */
data class TranscriptEntry(
    val id: Long,
    val fromUser: Boolean,
    val text: String,
    /**
     * 这条回复对应第几轮。只有回复侧有值。
     *
     * 结算记录是按轮次索引的，两边要靠它对上 —— 用列表下标会在将来支持
     * 分支与回溯之后立刻失效，那时同一个下标可能指向完全不同的内容。
     */
    val turn: Int? = null,
    /** 这条是同一句话的第几个版本（从 1 开始）。只有重新生成过才会大于 1。 */
    val versionIndex: Int = 1,
    /** 同一句话一共有几个版本。 */
    val versionCount: Int = 1,
)

/**
 * 导入进来的卡的概况，给界面显示用。
 *
 * 不直接把整张卡塞进界面状态：卡里有大段设定文本，每次界面重组都要跟着比较一遍，
 * 而界面要显示的其实只有这几个数字。
 */
data class CardSummary(
    val name: String,
    /** 讲故事用的设定条目有几条。 */
    val narrativeEntryCount: Int,
    /** 状态栏有几项。0 表示这张卡没有状态玩法。 */
    val stateFieldCount: Int,
    /** 读初始数值时跳过或拿不准的地方有几处。 */
    val noteCount: Int,
    /** 这张卡自己带了算数值的规则没有。 */
    val hasSettlementRules: Boolean,
)

/**
 * 这一局的卡和角色库里那张对不对得上。
 *
 * 「本局设置」里那一行同步入口就是按它来显示的。
 */
enum class CardSyncState {
    /** 这一局没有卡可同步：没导过卡，或者角色库里已经找不到它了。 */
    NoCard,

    /** 和角色库里那张一样，不用同步。 */
    Latest,

    /** 角色库里那张改过了，这一局还用着旧的。 */
    Behind,

    /**
     * 说不准新旧。角色库出现之前开的老存档没记过版本号，
     * 只能按名字找到同名卡 —— 让用户同步一次，之后就有版本号了。
     */
    Unknown,
}

/**
 * 压缩完之后要告诉用户的那一条。
 *
 * 只给分类和数字，具体说什么由界面决定。
 */
sealed interface CompactionNotice {

    /**
     * 压好了一卷，盖住了 [turnCount] 轮对话。
     *
     * 给的是轮数，不是「第几轮到第几轮」。轮次编号是内部用来挂记录的，
     * 在整棵对话树里唯一 —— 重新生成过就会跳号，报出来和用户数的对不上。
     */
    data class Compacted(val turnCount: Int) : CompactionNotice

    /** 把 [volumeCount] 卷合并成了一卷前情总览。 */
    data class Merged(val volumeCount: Int) : CompactionNotice

    /**
     * 现在没有可压的内容。
     *
     * 要如实说出来。不说的话用户点了按钮什么反应都没有，只会以为按钮坏了。
     */
    data object NothingToDo : CompactionNotice

    /**
     * 这次压缩没成。原文一个字都没动，下次可以再点。
     *
     * 带上失败原因。只说「没成功」的话，是网络断了、还是密钥过期、
     * 还是模型什么都没写，用户一个都分不出来，只能反复点。
     */
    data class Failed(val error: StreamError? = null) : CompactionNotice
}

/**
 * 界面上一张结算卡片要显示的内容。
 *
 * 它有两个来源：**正在跑的队列**（带排队、进行中这些中间状态），
 * 和**存档里读回来的**（重启之后只剩最终结果）。
 * 界面不该关心这份回执是哪来的，所以在这里合成一种形状。
 *
 * @property phase 为 null 表示这是从存档读回来的 —— 那一轮早就算完了，
 *   不存在「排队中」「正在算」这些中间状态。
 */
data class SettlementView(
    val turn: Int,
    val phase: SettlementPhase?,
    val receipt: SettlementReceipt,
    val usage: TokenUsage,
    val attempt: Int,
) {
    val status: SettlementStatus get() = receipt.status

    /** 能不能重算。正在排队或正在算的时候不给入口，再点只是多花一次钱。 */
    val retryable: Boolean
        get() = (phase == null || phase == SettlementPhase.Settled) &&
            status in setOf(
                SettlementStatus.Error,
                SettlementStatus.Stale,
                SettlementStatus.Interrupted,
            )
}

/** 界面需要的全部状态。 */
data class ChatUiState(
    //对话记录
    val transcript: List<TranscriptEntry> = emptyList(),
    //一次请求的完整状态枚举
    val turn: ChatTurnState = ChatTurnState(),
    /** 当前权威数值。来自状态仓，界面只读。 */
    val stateValues: Map<String, StateValue> = emptyMap(),
    /** 每一轮的结算记录，按提交顺序。 */
    val settlements: List<SettlementRecord> = emptyList(),
    /** 状态栏每一项该怎么显示（写数字还是画进度条）。 */
    val display: StateDisplayProfile = StateDisplayProfile(),
    /**
     * 状态栏上各项从左到右的顺序。
     *
     * 空表示没排过，这时状态栏自己按名字排。排过之后，收起那一行先显示
     * 排在前面的几项 —— 这正是「让用户把最想看的放前面」的意思。
     */
    val hudOrder: List<String> = emptyList(),
    /** 当前这张卡的头像文件名。没设过时为 null,界面退回显示首字。 */
    val cardAvatar: String? = null,
    /** 这一局的聊天页背景图文件名。没设过时为 null,用默认的那几团色晕。 */
    val chatBackground: String? = null,
    /** 卡库里的全部卡，最近用过的排在前面。角色页的网格就是它。 */
    val cards: List<StoredCard> = emptyList(),
    /**
     * 当前这一局用的是卡库里的第几版。为 null 表示这一局没有关联到卡库
     * （卡库出现之前开的老存档，或者干脆没导卡）。
     */
    val currentCardRevision: Long? = null,
    /**
     * 当前这一局用的是卡库里的哪张卡。为 null 表示没关联到卡库。
     *
     * 判断「落没落后」要用它而不是用名字 —— 改卡时角色名也可能被改掉。
     */
    val currentCardId: Long? = null,

    /** 当前用的角色卡概况。没导入卡时为 null，这时跑的是内置占位数值。 */
    val cardSummary: CardSummary? = null,
    /**
     * 当前这张卡本身。查看和编辑界面要读它的各个字段。
     *
     * 直接放整张卡，不把每个字段抄一份到界面状态里：抄一份就要多维护一处同步
     */
    val card: CharacterCard? = null,


    /** 当前打开的是哪一局。 */
    val currentSessionId: Long? = null,
    /** 当前这一局的标题，只给聊天顶栏。完整目录交给故事列表仓库。 */
    val currentSessionTitle: String? = null,
    /**
     * 从存档里读回来的结算回执，按轮次索引。
     *
     * 重启之后队列是空的，没有它的话所有回执都会消失 ——
     * 而状态栏的数值明明还在，一边有数字一边没有交代，看着像出了故障。
     */
    val restoredReceipts: Map<Int, SettlementView> = emptyMap(),
    /** 这次请求为了装进上下文而省略掉的历史条数。 */
    val droppedHistoryCount: Int = 0,
    /** 这次请求估算出来的输入长度。估算值，不是服务商的口径。 */
    val estimatedPromptTokens: Int = 0,
    /** 这次请求里设定、示范、历史、本轮各占多少。给占用条用。 */
    val tokenBreakdown: TokenBreakdown = TokenBreakdown(),
    /** 这一局已经压好的剧情摘要，按轮次先后。含那些因为切了版本而暂时不算数的。 */
    val volumes: List<StoredVolume> = emptyList(),
    /**
     * 当前这条线上**真正算数**的那些卷。
     *
     * 和 [volumes] 分开存，而不是用的时候再筛一遍：筛选要知道当前这条线上有哪些消息，
     * 那是在刷新对话时才拿得到的东西。在那里算好存下来，用的地方直接取。
     *
     * 为什么会有不算数的卷：压缩是按「当时那条线」压的。之后切回一个更早分叉的
     * 旧版本，那一卷讲的就是另一条线上的事了，不能再发给模型。
     */
    val activeVolumes: List<StoryVolume> = emptyList(),
    /** 正在压缩。期间不给再点，再点只是多花一次钱算同一段。 */
    val compacting: Boolean = false,
    /** 压缩完要显示的那条结果。为 null 表示没有待显示的结果。 */
    val compactionNotice: CompactionNotice? = null,
) {

    /**
     * 这一局的卡和角色库里那张对不对得上。界面据此决定给不给「同步」。
     *
     * 三种情况分开说，是因为「已经最新」和「不知道新旧」在界面上该写的话
     * 完全不一样 —— 对着一局老存档说「已经是最新的」会把人误导。
     */
    val cardSyncState: CardSyncState
        get() {
            // 没导卡的局没有卡可同步
            if (cardSummary == null) return CardSyncState.NoCard

            // 按编号找，不按名字找：改卡时可能连角色名一起改了，
            // 按名字就再也对不上，同步入口会凭空消失
            val mine = currentCardRevision
            val latest = currentCardId?.let { id -> cards.firstOrNull { it.id == id } }
            if (mine == null || latest == null) {
                // 卡库出现之前开的局，没记过用的是哪张卡的第几版。
                // 无从判断新旧，但按名字能找到同名卡时就让用户同步一次 ——
                // 同步完就有编号了，之后判断自然准确
                val byName = cards.firstOrNull { it.name == cardSummary.name }
                return if (byName == null) CardSyncState.NoCard else CardSyncState.Unknown
            }
            return if (latest.revision > mine) CardSyncState.Behind else CardSyncState.Latest
        }

    /** 有没有可同步的东西。两种「可以同步」的情况都算。 */
    val cardSyncAvailable: Boolean
        get() = cardSyncState == CardSyncState.Behind || cardSyncState == CardSyncState.Unknown

    /**
     * 已经压到第几轮。0 表示还没压过。只在内部判断用，不往界面上报。
     *
     * 只数算数的卷 —— 不算数的那些盖住的轮次要重新按原文发，
     * 不然切回旧版本之后那几轮就凭空消失了。
     */
    val compactedUpToTurn: Int
        get() = activeVolumes.maxOfOrNull { it.toTurn } ?: 0

    /**
     * 已经压成摘要的有几轮。
     *
     * 现算而不是存一个数：轮次编号会跳号，拿「最大编号」当轮数会偏大。
     * 数当前这条线上编号落在已压范围里的回复，才是真正压掉的轮数。
     */
    val compactedTurnCount: Int
        get() = if (compactedUpToTurn <= 0) {
            0
        } else {
            transcript.count { it.turn != null && it.turn <= compactedUpToTurn }
        }

    /**
     * 状态栏上「重新结算」该算哪一轮。
     *
     * 取最后一轮。为空的情况有两种：还没结算过任何一轮，或者当前有结算正在跑 ——
     * 后者不给入口，因为再点一次只是多花一次钱换同一个结果。
     *
     * 为什么状态栏也要有这个入口：回执卡片上的那个只在失败/过期/中断时出现，
     * 而「算成功了但结果不对」同样需要重算（模型漏算了某一项是常见情况），
     * 那种情况下卡片上没有按钮，用户就无路可走了。
     */
    val resettleTurn: Int?
        get() = when {
            settlements.any { it.status == SettlementStatus.Pending } -> null
            else -> settlements.lastOrNull()?.turn
        }

    /**
     * 取某一轮要显示的结算卡片。
     *
     * 正在跑的队列优先：它带着「排队中 / 正在算」这些中间状态，
     * 而存档里读回来的永远是最终结果。同一轮两边都有时，队列里的才是最新的。
     */
    fun settlementOf(turn: Int): SettlementView? {
        settlements.firstOrNull { it.turn == turn }?.let { record ->
            return SettlementView(
                turn = record.turn,
                phase = record.phase,
                receipt = record.outcome.receipt,
                usage = record.outcome.usage,
                attempt = record.attempt,
            )
        }
        return restoredReceipts[turn]
    }

    /**
     * 最近这一轮后台结算那次调用的用量。没结算过、或者数字还没回来时为 null。
     *
     * 存档里读回来的也算数：重启之后正文那笔没了，但结算这笔一直在库里。
     */
    val latestSettlementUsage: TokenUsage?
        get() {
            val turn = settlements.lastOrNull()?.turn
                ?: restoredReceipts.keys.maxOrNull()
                ?: return null
            return settlementOf(turn)?.usage?.takeIf { !it.isEmpty }
        }

    /**
     * 排在某一轮前面、还没跑完的任务数。
     *
     * 在界面侧算而不是让队列维护一个字段：它随时在变，存成字段就要考虑
     * 什么时候刷新；而这里每次重组现算一遍，天然不会过期。
     */
    fun queuedAhead(turn: Int): Int {
        val index = settlements.indexOfFirst { it.turn == turn }
        if (index <= 0) return 0
        return settlements.take(index).count { it.status == SettlementStatus.Pending }
    }

}

/**
 * 对话界面的状态持有者。
 *
 * 这里刻意只做三件事：搬运状态、拼装请求、管理进行中的任务。
 * 「一个事件该让状态变成什么样」的判断全部在引擎侧的状态机里完成 ——
 * 那部分可以离线逐条验证，放到这里就只能靠真机点一遍。
 *
 * ⚠️ 当前的对话记录是一个平铺列表，这是已知的临时做法。
 * 最终的消息结构需要支持分支与回溯，那依赖本地存储，属于后续工作。
 * 现在提前搭一个半成品的树结构没有意义，但要清楚这一块会被替换。
 */
/** 当前时间。单独抽出来，是为了把「取系统时间」这件事集中在一处。 */
private fun currentTimeMillis(): Long = System.currentTimeMillis()

class ChatViewModel(
    private val chatClient: ChatCompletionClient,
    private val credentialStore: CredentialStore,
    private val selectionStore: SelectionStore,
    private val appSettings: AppSettingsRepository,
    private val cardLibrary: CardLibraryRepository,
    private val storyCatalog: StoryCatalogRepository,
    private val storyResources: StoryResourcesRepository,
    private val settlementCoordinator: SettlementCoordinator,
    private val summaryCoordinator: SummaryCoordinator,
    private val chatStore: ChatStore,
    private val imageStore: ImageStore,
) : ViewModel() {

    private val _state: MutableStateFlow<ChatUiState>
    val state: StateFlow<ChatUiState>

    /** 进行中的请求。保留它才能在使用者要求停止时真正断开。 */
    private var streamJob: Job? = null

    /**
     * 这一轮的回复还没存进库。
     *
     * 🔴 没有它会出事：一次生成结束后，界面状态里仍然留着那段完整回复
     * （用量、停止原因都要靠它显示，不能一存完就清空）。此时任何一次
     * 「停止」都会把这段已经存过的文字**再存一遍**，于是对话里多出一条
     * 一模一样的回复。切换存档时会调用停止，所以切一次就多一条。
     */
    private var pendingReply: Boolean = false

    /**
     * 正在把回复写进库的那个任务。
     *
     * 切换存档前必须等它做完。不等的话会出现这种顺序：
     * 停止 → 开始写上一局的回复（卡在数据库这一步）→ 切到新局、各项编号被重置
     * → 写库任务恢复，把上一局的回复接到了新局的消息树上，还把新局的
     * 「聊到哪一条」改掉了。这种错一旦发生，两局的数据就缠在一起了
     */
    private var commitJob: Job? = null

    /** 下一条记录的标识。只增不减，保证同一次会话里不会重复。 */
    private var nextEntryId: Long = 0

    /**
     * 生成一条记录。
     *
     * 刻意在状态更新之外调用：状态更新的那个代码块在并发修改时可能被重跑，
     * 把自增放进去会让标识出现跳号甚至重复。
     */
    private fun newEntry(fromUser: Boolean, text: String, turn: Int? = null) =
        TranscriptEntry(id = nextEntryId++, fromUser = fromUser, text = text, turn = turn)

    // ------------------------------------------------------------------
    // 数值与结算
    // ------------------------------------------------------------------

    /**
     * 权威数值的持有者。
     *
     * 初始值目前来自内置占位档，接入外部设定之后换成从那里装载，
     * 这一行以下的所有逻辑都不用动。
     */
    private val stateStore = StateStore(PlaceholderStateProfile.initialValues)

    /**
     * 状态栏的字段定义。决定哪些路径合法、各自有什么约束。
     *
     * 导入角色卡时整份替换，所以是可变的。没导卡时用内置占位档，
     * 这样没有卡也能把结算链路跑起来看。
     */
    private var schema = PlaceholderStateProfile.schema

    /** 当前这张卡。没导入时为 null，这时按内置占位档跑。 */
    private var card: CharacterCard? = null
    private var activeStoryResources = StoryResourceSnapshot()

    /**
     * 卡作者写的字段说明。
     *
     * 它讲的是「哪一项什么时候该变、变多少」，这部分卡作者比我们清楚，
     * 所以照抄给模型当参考。
     *
     * 🔴 但它只是参考，**输出格式始终用我们自己的那套**。
     * 卡是按别的框架写的，里面往往带着那套框架的提交方式和路径写法；
     * 一旦拿它当指令，模型会按那一套输出，我们这边一个字段都认不出来。
     * 这是实测踩过的坑：整轮结算全废，界面上只剩一句「结算失败」。
     */
    private var cardFieldNotes: String? = null

    /**
     * 用户在编辑页给状态栏各项定过的显示方式（画成什么样、满格多少、用哪个图标）。
     *
     * 装载卡的时候算一次存着，不要每轮现读 —— 读它要把整张卡重新解析一遍，
     * 而「这一项画成什么样」在一局之内不会变。
     */
    private var savedPresentations: Map<String, FieldPresentation> = emptyMap()

    /**
     * 当前这张卡的状态栏排列顺序。空表示没排过。
     *
     * 存在本地、按卡分开 —— 它是「我习惯先看哪几项」的偏好，不该写进卡里。
     */
    private var hudOrder: List<String> = emptyList()

    /** 这一局的背景图文件。和 [ChatUiState.chatBackground] 保持同步。 */
    private var chatBackground: String? = null

    /** 已经结算过的最大轮次。回复定稿时加一，作为这一轮的编号。 */
    private var lastTurn: Int = 0

    /** 当前这一局的编号。为 null 表示还没建过存档（第一次发消息时会建）。 */
    private var sessionId: Long? = null

    /** 这一局的开局数值。每次回放都从它开始加。 */
    private var sessionInitialValues: Map<String, StateValue> = PlaceholderStateProfile.initialValues

    /** 最新的一条消息ID，当前聊到哪一条了。新消息挂在它下面。 */
    private var headMessageId: Long? = null

    /**
     * 轮次 → 那条回复在库里的编号。
     *
     * 状态变化记录要挂在具体某条消息上（切分支时靠它判断这次变化算不算发生过），
     * 而结算结果回来时手上只有轮次，所以这里留一张对照表。
     */
    private val messageIdByTurn = mutableMapOf<Int, Long>()

    /** 已经存过库的回执：轮次 → 第几次尝试。用来避免重复写库。 */
    private val persistedReceipts = mutableMapOf<Int, Int>()

    /**
     * 当前这一局的消息树。
     *
     * 留在内存里，是因为「这条有几个版本」「切到上一个版本」这些操作
     * 每次重组都要问，每次都去查库会让界面卡。
     * 任何改动消息的操作之后都要重建它 —— 树过期了，分支切换就会指向不存在的消息。
     */
    private var messageTree: MessageTree = MessageTree(emptyList())

    init {
        _state = MutableStateFlow(
            ChatUiState(
                // 没导入卡时也要有显示方案，否则状态栏上的占位数值全都只能写数字
                display = displayProfileOf(PlaceholderStateProfile.initialValues),
                hudOrder = hudOrder,
            ),
        )
        state = _state.asStateFlow()
    }

    /**
     * 结算队列。
     *
     * 一次只跑一个：多个结算同时改一份数值必然出乱子，而丢弃后来的那一轮
     * 又会让那一轮的变化永远不发生。排队是这两者之间唯一不丢数据的选择。
     *
     * 落盘这一步交给状态仓，队列自己不碰数值 —— 它只负责调度和版本比对。
     */
    private val settlementQueue = SettlementQueue(
        //将ViewModel的携程工作域作为队列的生命周期
        scope = viewModelScope,
        //当前状态结算的版本号
        revisionOf = { stateStore.revision },
        //提交方法
        commit = { receipt ->
            stateStore.commit(receipt.changes)
            persistStateEvents(receipt)
        },
        runner = ::runSettlement,
    )

    init {
        // 把数值和结算记录镜像进界面状态。
        // 界面只认一个状态对象，不直接订阅引擎里的多个来源 ——
        // 那会让「这一帧看到的数值和回执是不是同一时刻的」变得无法保证
        viewModelScope.launch {
            cardLibrary.cards.collect { cards ->
                _state.update { it.copy(cards = cards) }
            }
        }
        viewModelScope.launch {
            stateStore.values.collect { values ->
                _state.update { it.copy(stateValues = values) }
            }
        }
        viewModelScope.launch {
            settlementQueue.records.collect { records ->
                _state.update { it.copy(settlements = records) }
                persistSettledReceipts(records)
            }
        }
        restoreLatestSession()
    }

    // ------------------------------------------------------------------
    // 发送一条对话
    // ------------------------------------------------------------------

    fun send(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        // 已经有请求在跑时忽略。允许并发会让同一轮对话出现两份回复，
        // 而且使用者是在为两次调用付费
        if (_state.value.turn.isActive) return

        val snapshot = _state.value
        val settings = appSettings.state.value
        if (settings.modelId.isBlank()) {
            appSettings.reportIssue(ConfigIssue.MissingModel)
            return
        }
        val profile = settings.profile ?: return

        // 请求内容在追加这一条之前就定下来，避免「把本轮提问重复两次」这种顺序错误
        val outgoing = buildOutgoingMessages(snapshot.transcript, text)

        streamJob = viewModelScope.launch {
            val secret = credentialStore.read(settings.providerId)
            if (secret.isNullOrBlank()) {
                appSettings.reportIssue(ConfigIssue.MissingCredential)
                return@launch
            }

            // 先落库再上界面：界面上每条的标识直接用库里的编号。
            // 两套编号（内存一套、库里一套）会在重启后对不上，
            // 列表的滚动位置和结算记录都会错位
            val userEntry = persistAndBuildEntry(fromUser = true, text = text, turn = null)
            pendingReply = true
            _state.update {
                it.copy(
                    transcript = it.transcript + userEntry,
                    turn = ChatTurnState().started(),
                )
            }

            appSettings.dismissIssue()
            streamReply(profile, secret, settings.modelId, outgoing)
        }
    }

    /**
     * 发一次请求并把流式结果接到界面上。
     *
     * 发消息和重新生成都走这里。两者唯一的差别在于「要不要先往树上挂一条用户消息」，
     * 请求之后的处理完全一样，没必要写两遍。
     */
    private suspend fun streamReply(
        profile: ProviderProfile,
        credential: String,
        modelId: String,
        outgoing: List<ChatMessage>,
    ) {
        chatClient.stream(
            profile = profile,
            credential = credential,
            request = ChatCompletionRequest(modelId = modelId, messages = outgoing),
        ).collect { event ->
            _state.update { it.copy(turn = it.turn.reduce(event)) }
        }
        commitReply()
    }

    // ------------------------------------------------------------------
    // 改动已有消息
    // ------------------------------------------------------------------

    /**
     * 重新生成某条回复。
     *
     * 做法是把「聊到哪一条」退回它的上一条，然后重新发一次请求。
     * 新回复会挂在同一个上一条下面 —— 于是这句话就有了两个并列版本，
     * 旧的那条**完全没动**，随时可以切回去。
     *
     * 这就是消息树存在的意义：不需要删除、不需要覆盖，只是多挂了一条。
     */
    fun regenerate(messageId: Long) {
        if (_state.value.turn.isActive) return
        val target = messageTree.find(messageId) ?: return
        if (target.fromUser) return

        streamJob = viewModelScope.launch {
            // 退回上一条。注意这里不删旧回复，它仍挂在树上
            moveHeadTo(target.parentId)
            generateFromHead()
        }
    }

    /**
     * 改掉自己说过的话，并让模型重新接着回。
     *
     * 做法是**新开一条用户消息**挂在同一个上一条下面 —— 于是这句话有了两个版本，
     * 用 ‹ › 能在「我原本说的」和「我改成的」之间切换，各自带着各自的回复。
     *
     * 为什么不是原地改文字：原地改之后，旧回复是按旧说法生成的，却挂在新说法下面，
     * 前后对不上；而把旧说法也留成一个版本，两条线各自自洽，切过去看到的是
     * 当时完整的样子。
     *
     * 想单纯改个错字不另起版本，用「只保存」那个按钮。
     */
    fun editAndRegenerate(messageId: Long, text: String) {
        if (_state.value.turn.isActive) return
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val target = messageTree.find(messageId) ?: return

        streamJob = viewModelScope.launch {
            // 先退回这句话的上一条，新消息才会挂成它的兄弟而不是它的孩子
            headMessageId = target.parentId
            val entry = persistAndBuildEntry(fromUser = true, text = trimmed, turn = null)
            _state.update { it.copy(transcript = it.transcript + entry) }
            refreshFromHead()
            generateFromHead()
        }
    }

    /**
     * 从当前这条线的末尾接着生成一条回复。
     *
     * 不追加新的用户输入 —— 这条线最后一句本来就是用户说的话，
     * 再加一次就重复了。重新生成和「改完重新生成」都走这里。
     */
    private suspend fun generateFromHead() {
        val snapshot = _state.value
        val settings = appSettings.state.value
        val profile = settings.profile ?: return
        if (settings.modelId.isBlank()) {
            appSettings.reportIssue(ConfigIssue.MissingModel)
            return
        }
        val secret = credentialStore.read(settings.providerId)
        if (secret.isNullOrBlank()) {
            appSettings.reportIssue(ConfigIssue.MissingCredential)
            return
        }

        val outgoing = buildOutgoingMessages(_state.value.transcript, newInput = null)
        pendingReply = true
        _state.update { it.copy(turn = ChatTurnState().started()) }
        appSettings.dismissIssue()
        streamReply(profile, secret, settings.modelId, outgoing)
    }

    /**
     * 切到同一句话的另一个版本。
     *
     * @param delta -1 看上一个版本，+1 看下一个。
     *
     * 切过去之后要顺着那条分支一路走到它自己的末尾 —— 那个版本后面可能
     * 已经接着聊了好几轮，只显示它一条会让人以为后面的内容丢了。
     */
    fun switchVersion(messageId: Long, delta: Int) {
        if (_state.value.turn.isActive) return
        val versions = messageTree.alternativesOf(messageId)
        val current = versions.indexOfFirst { it.id == messageId }
        val target = versions.getOrNull(current + delta) ?: return

        viewModelScope.launch {
            moveHeadTo(messageTree.latestDescendantOf(target.id)?.id ?: target.id)
        }
    }

    /** 改掉一条消息的文字。 */
    fun editMessage(messageId: Long, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            chatStore.updateMessageText(messageId, trimmed)
            // 改文字不影响树的形状，但界面上那条要跟着变，所以照样整体刷一遍。
            // 单独改一条看着更省事，却要额外维护一条更新路径，不值得
            refreshFromHead()
        }
    }

    /**
     * 删掉一条消息。
     *
     * 挂在它后面的内容会一起删 —— 那些内容是接着这条往下写的，
     * 留着就成了没有上文的碎片。删完之后退回它的上一条。
     */
    fun deleteMessage(messageId: Long) {
        if (_state.value.turn.isActive) return
        val target = messageTree.find(messageId) ?: return
        viewModelScope.launch {
            chatStore.deleteMessages(messageTree.descendantsOf(messageId).toList())
            moveHeadTo(target.parentId)
        }
    }

    /** 把「聊到哪一条」挪到指定的消息上，并刷新界面。 */
    private suspend fun moveHeadTo(messageId: Long?) {
        headMessageId = messageId
        val session = sessionId
        if (session != null && messageId != null) {
            chatStore.updateHead(session, messageId, currentTimeMillis())
        }
        refreshFromHead()
    }

    /**
     * 停止。
     *
     * ⚠️ 语义是**停止接收和显示**，不等于让服务方停止生成。
     * 已经产生的开销不会因为这里断开而减少，界面文案必须如实说明这一点。
     */
    fun stop() {
        streamJob?.cancel()
        streamJob = null
        // 在这里直接改状态而不是依赖协程内部：协程已被取消，
        // 里面再想更新状态就得特意绕过取消机制，不值得
        _state.update { it.copy(turn = it.turn.cancelled()) }
        // 定稿要写库，所以得起一个协程。不能复用刚才那个 —— 它已经被取消了，
        // 在被取消的协程里做挂起调用会立刻再抛一次取消
        commitJob = viewModelScope.launch { commitReply() }
    }

    /**
     * 把本轮已产出的回复定稿进对话记录。
     *
     * 中止和失败的情况同样要定稿 —— 那些内容已经生成、也已经计费，
     * 丢掉它对使用者只有损失。
     */
    private suspend fun commitReply() {
        // 模型仍有可能自己吐出状态块（它见过太多这种例子）。
        // 这里统一清一次：留着它既会在界面上显示成乱码一样的东西，
        // 也会进到下一轮的历史里，把这个习惯一直传下去
        // 没有待定稿的内容就直接走开。界面状态里那段文字是上一轮留下来给
        // 用量展示用的，不是新产出的内容
        if (!pendingReply) return
        pendingReply = false

        val reply = CardTextSanitizer.stripStatusBlocks(_state.value.turn.text)
        if (reply.isBlank()) return
        val turn = ++lastTurn
        val replyEntry = persistAndBuildEntry(fromUser = false, text = reply, turn = turn)
        _state.update { it.copy(transcript = it.transcript + replyEntry) }
        messageIdByTurn[turn] = replyEntry.id
        submitSettlement(turn, reply)
        // 树要跟着重建：刚挂上去的这条可能是某句话的第二个版本，
        // 不重建的话界面上算不出「2/2」，左右切换也找不到另一个版本
        refreshMessageTree()
        // 这一轮结束了，看看旧历史是不是该压一压了。
        // 手动模式下这里直接返回，不做任何事
        maybeAutoCompact()
    }

    // ------------------------------------------------------------------
    // 结算
    // ------------------------------------------------------------------

    /**
     * 把刚定稿的这一轮送去结算。
     *
     * 刻意等正文完全收完才发起，而不是边收边算：数值要依据的是整段内容，
     * 只看到一半就下结论必然算错，而且算完还得推翻重算，等于白花一次钱。
     *
     * 被中断的那一轮同样会送去结算 —— 已经产出的内容里可能确实发生了事情，
     * 它既然已经计费，就不该再白白丢掉里面的数值变化。
     */
    private fun submitSettlement(turn: Int, narrative: String) {
        if (!AppSwitches.ENABLE_SETTLEMENT) return
        if (schema.fields.isEmpty()) return
        settlementQueue.submit(buildTask(turn, narrative))
    }

    /**
     * 重新结算某一轮。
     *
     * 关键在于**重新取一次快照**，而不是把原来那个任务再提交一遍：
     * 原任务里的数值是当时的，拿它去算只会又得到一个基于旧前提的结果，
     * 再一次被判作废。
     */
    fun retrySettlement(turn: Int) {
        // 队列里还留着这一轮就用它的正文；重启之后队列是空的，
        // 那就从对话记录里取那条回复的原文 —— 要算的本来就是它
        val narrative = settlementQueue.recordOf(turn)?.task?.narrative
            ?: _state.value.transcript.firstOrNull { it.turn == turn }?.text
            ?: return
        settlementQueue.submit(buildTask(turn, narrative))
    }

    /**
     * 停掉正在进行的结算。
     *
     * 和停止正文一样，它停的是这边的等待，服务方那边可能照样把这次算完，
     * 开销不一定减少。被停掉的那一轮会留在界面上标为中断，而不是无声消失。
     */
    fun cancelSettlement() = settlementQueue.cancelActive()

    /**
     * 构建一次输入请求
     */
    private fun buildTask(turn: Int, narrative: String): SettlementTask {
        // 值和版本号必须来自同一次快照，分两次读会出现版本号已经变了、
        // 值还是旧的这种错位，之后的过期判定会得出相反的结论
        val snapshot = stateStore.snapshot()
        return SettlementTask(
            turn = turn,
            basedOnRevision = snapshot.revision,
            narrative = narrative,
            stateSnapshot = snapshot.values,
            schema = schema,
        )
    }

    /**
     * 真正去跑一次结算。
     *
     * 配置不全时返回一份失败回执，而不是抛异常：对这一轮来说结果是一样的
     * （没算成），但返回回执能让界面保留重算入口，抛异常只会留下一条日志。
     */
    private suspend fun runSettlement(task: SettlementTask): SettlementOutcome {
        val snapshot = _state.value
        val settings = appSettings.state.value
        val profile = settings.profile
        val secret = credentialStore.read(settings.providerId)
        if (profile == null || secret.isNullOrBlank() || settings.modelId.isBlank()) {
            return SettlementOutcome(
                turn = task.turn,
                basedOnRevision = task.basedOnRevision,
                receipt = SettlementReceipt(turn = task.turn, status = SettlementStatus.Error),
            )
        }
        return settlementCoordinator.settle(
            profile = profile,
            credential = secret,
            // 暂时和正文用同一个模型。两者迟早要分开配置：结算是一次格式明确的
            // 归纳工作，用更便宜的模型就够，而正文要的是文笔
            modelId = appSettings.state.value.modelId,
            task = task,
            fieldNotes = cardFieldNotes,
        )
    }

    /**
     * 拼这次要发出去的全部消息。
     *
     * @param newInput 用户这次说的话。为 null 表示重新生成 ——
     *   那时这条线最后一句本来就是用户的提问，再追加一次就重复了。
     */
    /**
     * 拼这次要发出去的全部消息，并裁到上下文装得下。
     *
     * @param newInput 用户这次说的话。为 null 表示重新生成 ——
     *   那时这条线最后一句本来就是用户的提问，再追加一次就重复了。
     *
     * 分成三段来拼，是因为三段能不能被裁掉完全不同：
     * 开头的设定和队尾的要求一条都不能少，只有中间的来回对话可以丢。
     */
    private fun buildOutgoingMessages(
        history: List<TranscriptEntry>,
        newInput: String?,
    ): List<ChatMessage> {
        val fit = assemblePrompt(history, newInput)
        publishContextUsage(fit)
        return fit.messages
    }

    /**
     * 把这次要发出去的内容拼好，顺便算出各段占了多少。**不改任何界面状态。**
     *
     * 和 [buildOutgoingMessages] 分开，是因为「算一次占用」和「发一次请求」
     * 不总是同时发生：压缩完历史变了，但并没有要发东西 ——
     * 那时也要能把占用重新算一遍，否则界面上那条占用条要等到下次发消息才变。
     */
    private fun assemblePrompt(
        history: List<TranscriptEntry>,
        newInput: String?,
    ): TokenFit {
        val settings = appSettings.state.value
        val leading = mutableListOf<ChatMessage>()
        val tail = mutableListOf<ChatMessage>()
        var examples = emptyList<ChatMessage>()

        // 已经压成摘要的那些轮次不再发原文。
        // 摘要和原文同时发等于白压一次，还多花了一次钱
        val remaining = historyAfterCompaction(history)
        val summarySection = SummaryPromptBuilder.volumesSection(_state.value.activeVolumes)

        // 导入了卡就按卡拼开头的系统消息：角色设定、命中的世界观条目、
        // 以及当前状态栏的数值（只让模型看，不让它在正文里写数值）
        val currentCard = card
        if (currentCard != null) {
            val fit = assembleNarrativeRequest(
                card = currentCard,
                history = remaining.mapNotNull { entry ->
                    entry.text.takeIf { it.isNotBlank() }?.let {
                        ChatMessage(if (entry.fromUser) ChatRole.User else ChatRole.Assistant, it)
                    }
                },
                newInput = newInput,
                recentTexts = remaining.map { it.text } + listOfNotNull(newInput),
                stateValues = if (AppSwitches.SEND_STATE_WITH_NARRATIVE) stateStore.values.value else emptyMap(),
                globalPreset = settings.narrativePreset.takeIf { settings.narrativePresetEnabled && it.isNotBlank() },
                storySummary = summarySection,
                storyResources = activeStoryResources,
            )
            publishContextUsage(fit)
            return fit
        }
        // 没导卡也可能压过。这时上面的卡装配不走，摘要不能再漏掉。
        return TokenBudget.fit(
            leading = summarySection?.let { listOf(ChatMessage(ChatRole.System, it)) }.orEmpty(),
            history = remaining.mapNotNull { entry ->
                entry.text.takeIf { it.isNotBlank() }?.let {
                    ChatMessage(if (entry.fromUser) ChatRole.User else ChatRole.Assistant, it)
                }
            },
            tail = newInput?.let { listOf(ChatMessage(ChatRole.User, it)) }.orEmpty(),
        )
    }

    /** 把一次组装的估算结果写到界面上。占用条和「已省略几条」都从这里更新。 */
    private fun publishContextUsage(fit: TokenFit) {
        _state.update {
            it.copy(
                droppedHistoryCount = fit.droppedCount,
                estimatedPromptTokens = fit.estimatedTokens,
                tokenBreakdown = fit.breakdown,
            )
        }
    }

    /**
     * 重新算一遍当前占用，不动任何消息。
     *
     * 压缩完、切存档之后都要调它 —— 这些操作都会改变「下次要发出去的内容」，
     * 但都没有真的发东西。不重算的话，占用条会停在旧数字上，
     * 直到用户发下一条消息才变，看起来像压缩没起作用。
     *
     * 传 null 当「这一轮用户说的话」：确实还没说，算出来的就是此刻的真实占用。
     */
    fun refreshContextUsage() {
        val snapshot = _state.value
        publishContextUsage(assemblePrompt(snapshot.transcript, newInput = null))
    }

    /**
     * 去掉已经压成摘要的那些轮次，只留后面的原文。
     *
     * 只有 AI 的回复带轮次编号，用户那条是 null。所以这里不逐条判断，
     * 而是找出「最后一条属于已压轮次的回复」，把它和它前面的全部切掉 ——
     * 这样同一轮里用户说的那句也会跟着走，不会剩下一句孤零零的提问。
     */
    private fun historyAfterCompaction(history: List<TranscriptEntry>): List<TranscriptEntry> {
        val compactedUpTo = _state.value.compactedUpToTurn
        if (compactedUpTo <= 0) return history

        val lastCompacted = TurnSlices.lastIndexUpTo(history.map { it.turn }, compactedUpTo)
        return if (lastCompacted < 0) history else history.drop(lastCompacted + 1)
    }

    // ------------------------------------------------------------------
    // 摘要压缩
    // ------------------------------------------------------------------

    /**
     * 用户点「压缩历史」。
     *
     * 把旧的那些轮次交给模型总结成一卷，之后这些轮次不再发原文、只发摘要。
     * 最近若干轮保持原文不动。
     */
    fun compactNow() {
        runCompaction(AppSwitches.KEEP_RECENT_TURNS)
    }

    /** 清掉压缩结果提示。 */
    fun dismissCompactionNotice() {
        _state.update { it.copy(compactionNotice = null) }
    }

    /**
     * 是否需要压缩上下文
     *
     * 手动模式下这里什么都不做 —— 判断交给 [CompactionPlanner]，
     * 这里不重复一遍「现在是什么模式」的逻辑。
     */
    private fun maybeAutoCompact() {
        if (AppSwitches.COMPACTION_TRIGGER == CompactionTrigger.Manual) return
        runCompaction(AppSwitches.KEEP_RECENT_TURNS, auto = true)
    }

    /**
     * 跑一次压缩。
     *
     * ## 这一步的顺序很要紧
     *
     * ```
     * 算出该压哪几轮 ──► 把那几轮原文拼成一段 ──► 请求模型总结
     *   ──► 存成新的一卷 ──► 刷新界面
     * ```
     *
     * **先存新卷，再删旧卷**（合并那条路）。顺序反了的话，中间一旦失败，
     * 那几十轮剧情就彻底没了 —— 原文早就不发了，摘要又被删了。
     *
     * @param auto 是否自动触发。自动触发时不弹「没有可压的内容」——
     *   那是每轮都会发生的正常情况，弹出来只是噪音。
     */
    private fun runCompaction(keepRecentTurns: Int, auto: Boolean = false) {
        val session = sessionId ?: return
        if (_state.value.compacting) return

        val snapshot = _state.value
        val settings = appSettings.state.value
        // 只认当前这条线上算数的卷。
        // 用全部卷的话，切回旧版本之后会以为「这些轮次早压过了」而不再压，
        // 可那几卷讲的是另一条线上的事，这条线上的旧轮次就一直按原文发着
        val volumes = snapshot.activeVolumes
        val completedTurns = snapshot.transcript.mapNotNull { it.turn }.sorted()

        val plan = CompactionPlanner.plan(
            completedTurns = completedTurns,
            volumes = volumes,
            trigger = AppSwitches.COMPACTION_TRIGGER,
            keepRecentTurns = keepRecentTurns,
            estimatedPromptTokens = snapshot.estimatedPromptTokens,
            contextTokens = TokenBudget.DEFAULT_CONTEXT_TOKENS,
            volumeTokens = TokenBudget.estimate(
                SummaryPromptBuilder.volumesSection(volumes).orEmpty(),
            ),
        )

        if (plan is CompactionPlan.Nothing) {
            if (!auto) _state.update { it.copy(compactionNotice = CompactionNotice.NothingToDo) }
            return
        }

        val profile = settings.profile ?: return

        _state.update { it.copy(compacting = true, compactionNotice = null) }

        viewModelScope.launch {
            // 凭据是挂起读的，必须在协程里取
            val credential = credentialStore.read(settings.providerId)
            if (credential.isNullOrBlank()) {
                _state.update {
                    it.copy(compacting = false)
                }
                appSettings.reportIssue(ConfigIssue.MissingCredential)
                return@launch
            }

            val notice = runCatching {
                when (plan) {
                    is CompactionPlan.NewVolume -> compactNewVolume(session, snapshot, plan, profile, credential)
                    is CompactionPlan.MergeVolumes -> mergeVolumes(session, plan, profile, credential)
                    CompactionPlan.Nothing -> CompactionNotice.NothingToDo
                }
            }.getOrElse { CompactionNotice.Failed() }

            _state.update { it.copy(compacting = false, compactionNotice = notice) }
            // 它会一并把占用条重算好 —— 卷和对话线都在里面刷新
            refreshFromHead()
        }
    }

    /** 把计划里那几轮压成新的一卷。 */
    private suspend fun compactNewVolume(
        session: Long,
        snapshot: ChatUiState,
        plan: CompactionPlan.NewVolume,
        profile: ProviderProfile,
        credential: String,
    ): CompactionNotice {
        val transcript = transcriptTextOf(snapshot.transcript, plan.fromTurn, plan.toTurn)
        if (transcript.isBlank()) return CompactionNotice.NothingToDo

        val outcome = summaryCoordinator.summarize(
            profile = profile,
            credential = credential,
            request = SummaryPromptBuilder.buildVolumeRequest(
                modelId = appSettings.state.value.modelId,
                transcript = transcript,
            ),
        )
        // 拿不到内容就什么都不改。存一个空卷会永久顶替掉那几轮原文，
        // 表现成「它把中间那一段完全忘了」，极难定位
        val text = outcome.text ?: return CompactionNotice.Failed(outcome.error)

        chatStore.saveVolume(
            sessionId = session,
            volume = StoryVolume(
                index = plan.volumeIndex,
                fromTurn = plan.fromTurn,
                toTurn = plan.toTurn,
                text = text,
                // 记下压这一卷时停在哪条消息上。以后切了版本，
                // 靠它判断这一卷讲的还是不是当前这条线上的事
                basedOnMessageId = headMessageId,
            ),
            createdAt = currentTimeMillis(),
        )
        // 这一段里有几条带编号的回复，就是压掉了几轮。
        // 不能用「结束编号 - 起始编号 + 1」—— 编号会跳号，那样算出来偏大
        val turnCount = snapshot.transcript.count {
            it.turn != null && it.turn >= plan.fromTurn && it.turn <= plan.toTurn
        }
        return CompactionNotice.Compacted(turnCount = turnCount)
    }

    /** 把几卷合并成一卷前情总览。 */
    private suspend fun mergeVolumes(
        session: Long,
        plan: CompactionPlan.MergeVolumes,
        profile: ProviderProfile,
        credential: String,
    ): CompactionNotice {
        val outcome = summaryCoordinator.summarize(
            profile = profile,
            credential = credential,
            request = SummaryPromptBuilder.buildMergeRequest(
                modelId = appSettings.state.value.modelId,
                volumes = plan.volumes,
            ),
        )
        val text = outcome.text ?: return CompactionNotice.Failed(outcome.error)

        // 🔴 先存后删。反过来的话，中间一旦失败那几十轮剧情就彻底没了
        chatStore.saveVolume(
            sessionId = session,
            volume = StoryVolume(
                index = 1,
                fromTurn = plan.volumes.minOf { it.fromTurn },
                toTurn = plan.volumes.maxOf { it.toTurn },
                text = text,
                merged = true,
                basedOnMessageId = headMessageId,
            ),
            createdAt = currentTimeMillis(),
        )
        // 🔴 只删被合并掉的那几卷，不能删全部。
        // 库里可能还存着压在别的分支上的卷（这次没参与合并），
        // 一起删掉的话，切回那条分支就再也拿不回它的摘要了
        // 按「轮次范围」认那几卷，不按文本：文本可能重复，范围是唯一的
        val mergedRanges = plan.volumes.map { it.fromTurn to it.toTurn }.toSet()
        chatStore.deleteVolumes(
            _state.value.volumes
                .filter { (it.volume.fromTurn to it.volume.toTurn) in mergedRanges }
                .map { it.id },
        )
        return CompactionNotice.Merged(volumeCount = plan.volumes.size)
    }

    /**
     * 把指定轮次范围内的对话拼成一段文字，交给模型去总结。
     *
     * 用户那条不带轮次编号，所以这里按「轮次区间内的回复」划边界：
     * 一旦越过了区间末尾就停下，前面的全收。
     */
    private fun transcriptTextOf(
        transcript: List<TranscriptEntry>,
        fromTurn: Int,
        toTurn: Int,
    ): String {
        val range = TurnSlices.indicesOf(transcript.map { it.turn }, fromTurn, toTurn) ?: return ""

        return transcript.subList(range.first, range.last + 1)
            .filter { it.text.isNotBlank() }
            .joinToString("\n\n") { entry ->
                val speaker = if (entry.fromUser) "玩家" else "叙述"
                "$speaker：${entry.text}"
            }
    }

    // ------------------------------------------------------------------
    // 存档
    // ------------------------------------------------------------------

    /**
     * 把一条消息写进库，并返回界面要用的那一条。
     *
     * 界面上每条的标识直接用库里的编号，不另起一套。两套编号会在重启后对不上 ——
     * 列表的滚动位置、结算记录挂在哪条，全都会错位。
     */
    private suspend fun persistAndBuildEntry(
        fromUser: Boolean,
        text: String,
        turn: Int?,
    ): TranscriptEntry {
        val session = ensureSession()
        val now = currentTimeMillis()
        val id = chatStore.appendMessage(
            sessionId = session,
            parentId = headMessageId,
            fromUser = fromUser,
            text = text,
            turn = turn,
            createdAt = now,
        )
        // 新消息挂在上一条下面，然后它自己成为新的「聊到哪了」。
        // 这一步就是分支的全部机制：以后要从更早一条重新长，
        // 只要把 headMessageId 指回那一条，新消息自然挂到它下面去
        headMessageId = id
        chatStore.updateHead(session, id, now)
        return TranscriptEntry(id = id, fromUser = fromUser, text = text, turn = turn)
    }

    /**
     * 重建消息树，并把版本标记刷到界面上。
     *
     * 只重建树、不动状态栏：这里的调用时机是「刚追加了一条消息」，
     * 数值该怎么变由结算决定，不该在这里顺手算一遍。
     */
    private suspend fun refreshMessageTree() {
        val session = sessionId ?: return
        messageTree = MessageTree(chatStore.messagesOf(session))
        _state.update { current ->
            current.copy(
                transcript = current.transcript.map { entry ->
                    val versions = messageTree.alternativesOf(entry.id)
                    entry.copy(
                        versionIndex = versions.indexOfFirst { it.id == entry.id } + 1,
                        versionCount = versions.size,
                    )
                },
            )
        }
    }

    /** 取当前这一局；还没有就建一个。 */
    private suspend fun ensureSession(): Long {
        sessionId?.let { return it }
        val created = chatStore.createSession(
            title = card?.name ?: UNTITLED_SESSION,
            cardJson = card?.rawJsonText(),
            createdAt = currentTimeMillis(),
        )
        sessionId = created
        return created
    }

    /**
     * 把这一轮的状态变化写进库。
     *
     * 顺序号从库里要，不在内存里累加：内存里的计数在重启后会从头开始，
     * 新记录就排到了旧记录前面，回放结果全乱。
     */
    private fun persistStateEvents(receipt: SettlementReceipt) {
        if (receipt.changes.isEmpty()) return
        val session = sessionId ?: return
        val messageId = messageIdByTurn[receipt.turn] ?: return
        val revision = stateStore.revision
        viewModelScope.launch {
            val start = chatStore.nextEventSequence(session)
            chatStore.appendStateEvents(
                sessionId = session,
                events = StateEventLog.eventsOf(receipt, messageId, start, revision),
            )
        }
    }

    /**
     * 把已经出结果的回执写进库。
     *
     * 只存已经跑完的：排队中、正在算这些中间状态存下去没有意义，
     * 重启之后它们也不可能接着跑。
     *
     * 记下已经存过哪一份（轮次 + 第几次尝试），避免每次状态流动都重写一遍库 ——
     * 一轮结算期间这个流会动好几次，不挡住就是好几次无谓的磁盘写入。
     */
    private fun persistSettledReceipts(records: List<SettlementRecord>) {
        val session = sessionId ?: return
        records.forEach { record ->
            if (record.phase != SettlementPhase.Settled) return@forEach
            val messageId = messageIdByTurn[record.turn] ?: return@forEach
            if (persistedReceipts[record.turn] == record.attempt) return@forEach
            persistedReceipts[record.turn] = record.attempt

            val receipt = record.outcome.receipt
            viewModelScope.launch {
                chatStore.saveReceipt(
                    sessionId = session,
                    receipt = StoredReceipt(
                        messageId = messageId,
                        turn = record.turn,
                        status = receipt.status.name,
                        summary = receipt.summary,
                        changesJson = ReceiptJson.encodeChanges(receipt.changes),
                        failuresJson = ReceiptJson.encodeFailures(receipt.failures),
                        usageTotalTokens = record.outcome.usage.totalTokens,
                        usageCost = record.outcome.usage.cost,
                        attempt = record.attempt,
                        createdAt = currentTimeMillis(),
                    ),
                )
            }
        }
    }

    /** 把存档里的回执读回来，按轮次索引好给界面用。 */
    private suspend fun loadRestoredReceipts(sessionId: Long): Map<Int, SettlementView> =
        chatStore.receiptsOf(sessionId).associate { stored ->
            stored.turn to SettlementView(
                turn = stored.turn,
                // 从存档读回来的没有中间状态，这里留空正是为了让界面知道这一点
                phase = null,
                receipt = SettlementReceipt(
                    turn = stored.turn,
                    status = statusOf(stored.status),
                    summary = stored.summary,
                    changes = ReceiptJson.decodeChanges(stored.changesJson),
                    failures = ReceiptJson.decodeFailures(stored.failuresJson),
                ),
                usage = TokenUsage(
                    totalTokens = stored.usageTotalTokens,
                    cost = stored.usageCost,
                ),
                attempt = stored.attempt,
            )
        }

    /** 状态名对不上就当失败处理，不让一条坏记录毁掉整局存档。 */
    private fun statusOf(name: String): SettlementStatus =
        SettlementStatus.entries.firstOrNull { it.name == name } ?: SettlementStatus.Error

    /** 启动时恢复最近玩过的那一局。 */
    private fun restoreLatestSession() {
        viewModelScope.launch {
            chatStore.loadLatestSession()?.let { applySession(it) }
            refreshSessions()
        }
    }

    /** 备份导入完成后，由 App 根节点通知这里重新读取故事和卡库。 */
    suspend fun refreshStories() = refreshSessions()

    /** 修改当前存档的标题，保存完成后通知设置页关闭编辑框。 */
    fun renameCurrentSession(title: String, onSaved: () -> Unit = {}) {
        val renamed = title.trim()
        val target = sessionId ?: return
        if (renamed.isEmpty() || renamed == _state.value.currentSessionTitle) return
        viewModelScope.launch {
            chatStore.renameSession(target, renamed)
            // 通知先检查用户是否已切到别的一局，避免把旧标题写到新局上。
            if (sessionId == target) {
                _state.update { it.copy(currentSessionTitle = renamed) }
            }
            // 同一个刷新出口让故事列表和聊天顶栏同步更新，并保留原时间顺序。
            refreshSessions()
            onSaved()
        }
    }

    /** 切换到另一局存档。 */
    fun openSession(targetId: Long) {
        if (targetId == sessionId) return
        // 正在生成才需要停。没在生成时调用停止没有意义，
        // 还会顺带把界面标成「已停止显示」，让人以为出了什么事
        if (_state.value.turn.isActive) stop()
        viewModelScope.launch {
            // 等已经生成的部分写完库再切。那些内容是计过费的，不该因为切存档就丢掉
            commitJob?.join()
            chatStore.loadSession(targetId)?.let { applySession(it) }
            refreshSessions()
        }
    }

    /** 删掉一局存档。删的是当前这局时，自动切到剩下最近的那局。 */
    fun deleteSession(targetId: Long) {
        viewModelScope.launch {
            // 这一局配的背景图也跟着删，不然删了几局会攒下一堆没人用的图
            imageStore.delete(selectionStore.readChatBackground(targetId))
            selectionStore.writeChatBackground(targetId, null)
            chatStore.deleteSession(targetId)
            if (targetId == sessionId) {
                clearCurrentSession()
                chatStore.loadLatestSession()?.let { applySession(it) }
            }
            refreshSessions()
        }
    }

    /** 重新读一遍存档列表。 */
    private suspend fun refreshSessions() {
        cardLibrary.refresh()
        val sessions = chatStore.listSessions()
        // 补卡那一步可能刚给这一局记上「用的是哪张卡的第几版」，而界面状态里
        // 还是装载时读到的那份（老存档读到的是两个 null）。这里重新读一遍，
        // 否则「要不要显示同步入口」会一直按过期的值判断
        val current = sessionId?.let { chatStore.loadSession(it) }
        _state.update {
            it.copy(
                currentSessionId = sessionId,
                currentSessionTitle = sessions.firstOrNull { it.id == sessionId }?.title,
                currentCardId = current?.cardId ?: it.currentCardId,
                currentCardRevision = current?.cardRevision ?: it.currentCardRevision,
            )
        }
        // 目录和当前会话的内部状态分开发布；切档、删档、备份之后都经过这里。
        storyCatalog.replace(sessions)
        // 目录和当前会话的内部状态分开发布；切档、删档、备份之后都经过这里。
    }

    /**
     * 把一局存档装载进来。
     *
     * 装载顺序是有讲究的：先把卡读回来（它决定状态栏有哪些项），
     * 再按消息树找出当前这条线，最后只回放这条线上的变化记录。
     * 顺序错了会出现「状态栏的项还是上一局的，而数值已经是这一局的」。
     */
    private suspend fun applySession(session: SessionRecord) {
        clearCurrentSession()
        sessionId = session.id

        // 卡原文存着，字段清单和开局值当场重新推导。
        // 推导是纯算、结果固定，存一份反而多一个会和卡不一致的地方
        val restoredCard = session.cardJson
            ?.let { CharacterCardParser.parse(it) as? CardParseResult.Success }
            ?.card
        val init = restoredCard?.let { CardStateInitializer.extract(it) }
        val initialValues = if (restoredCard == null) {
            PlaceholderStateProfile.initialValues
        } else {
            expandMacros(init?.values ?: emptyMap(), restoredCard.name)
        }
        card = restoredCard
        activeStoryResources = StoryResourceSnapshot.decode(session.storyResourcesJson)
        schema = if (restoredCard == null) {
            PlaceholderStateProfile.schema
        } else {
            init?.schema ?: StateSchema(fields = emptyMap())
        }
        cardFieldNotes = restoredCard?.let { source ->
            CardPromptAssembler.settlementRules(source)
                ?.let { CardMacros.expand(it, CardPromptAssembler.DEFAULT_USER_NAME, source.name) }
        }
        savedPresentations = restoredCard?.let { CardStateEditor.savedPresentations(it) }.orEmpty()
        // 状态栏顺序按卡存的，换卡要重新读一份
        hudOrder = session.cardId?.let { selectionStore.readHudOrder(it) }.orEmpty()
        // 背景按这一局存：同一张卡开几局可以各有各的氛围
        chatBackground = selectionStore.readChatBackground(session.id)

        headMessageId = session.headMessageId
        sessionInitialValues = initialValues
        refreshFromHead()

        _state.update { current ->
            current.copy(
                card = restoredCard,
                cardSummary = restoredCard?.let { summaryOf(it, schema.fields.size, init?.notes?.size ?: 0) },
                currentSessionId = session.id,
                // 这一局用的是哪一版卡。老存档没有这个值，为 null ——
                // 那时不给「同步」入口，因为无从判断落后几版
                currentCardRevision = session.cardRevision,
                currentCardId = session.cardId,
                cardAvatar = restoredCard?.let { CardExtras.avatarOf(it) },
                chatBackground = chatBackground,
            )
        }
        appSettings.dismissIssue()
    }

    /**
     * 按「当前聊到哪一条」把界面和状态栏整个刷一遍。
     *
     * 所有会改动消息结构的操作（发消息、重新生成、切版本、编辑、删除）
     * 最后都走这一个口子。走同一条路的好处是：界面、状态栏、轮次编号
     * 三者永远是同一时刻算出来的，不会出现「对话换了而状态栏没换」。
     */
    private suspend fun refreshFromHead() {
        val session = sessionId ?: return

        val allMessages = chatStore.messagesOf(session)
        messageTree = MessageTree(allMessages)
        // 从「聊到哪一条」往上回溯就是当前这条线。
        // 别的分支上的消息也都在库里，只是这次不显示
        val line = messageTree.lineageOf(headMessageId)
        val lineIds = line.map { it.id }.toSet()

        val events = chatStore.stateEventsOf(session)
        // 回放完再按卡里现在的字段清单滤一道：卡里删掉的那一项，如果这一局
        // 有过它的变化记录，回放会照样把它算出来，状态栏上就看着像没删掉
        val values = schema.keepKnown(
            StateEventLog.replayOnLine(sessionInitialValues, events, lineIds),
        )
        val revision = StateEventLog.revisionOf(events, lineIds)
        stateStore.restore(values, revision)

        // 🔴 轮次编号要在**整局内唯一**，所以从这一局的全部消息里取最大值，
        // 不能只看当前这条线。
        //
        // 只看当前线会出事：重新生成时先退回上一条，那条线上就没有回复了，
        // 于是编号归零，新回复又拿到 1 号 —— 两个版本的编号撞车。
        // 结算回执是按编号挂的，撞车之后切回旧版本会看到新版本的回执。
        lastTurn = allMessages.mapNotNull { it.turn }.maxOrNull() ?: 0

        // 对照表收全局的，不只是当前线上的。切版本时要靠它找回那条消息
        messageIdByTurn.clear()
        allMessages.forEach { message -> message.turn?.let { messageIdByTurn[it] = message.id } }

        val restored = loadRestoredReceipts(session)
        val volumes = chatStore.volumesOf(session)
        // 挑出当前这条线上还算数的卷。切版本之后，压在别的分支上的那些就不算了 ——
        // 它们讲的是另一条线上发生的事
        val active = VolumeValidity.activeVolumes(volumes.map { it.volume }, lineIds)

        _state.update { current ->
            current.copy(
                restoredReceipts = restored,
                volumes = volumes,
                activeVolumes = active,
                transcript = line.map { message ->
                    // 同一个上一条下面挂着的那些，就是这句话的几个版本
                    val versions = messageTree.alternativesOf(message.id)
                    TranscriptEntry(
                        id = message.id,
                        fromUser = message.fromUser,
                        text = message.text,
                        turn = message.turn,
                        versionIndex = versions.indexOfFirst { it.id == message.id } + 1,
                        versionCount = versions.size,
                    )
                },
                display = displayProfileOf(values),
                hudOrder = hudOrder,
            )
        }

        // 对话线变了，下次要发出去的内容也就变了，占用条跟着重算。
        // 放在这个函数的最后：上面那些 _state.update 都得先落下去，
        // 否则这里算的还是上一刻的对话和卷
        refreshContextUsage()
    }

    /**
     * 清掉当前这一局在内存里留下的东西。
     *
     * 换局前必须清干净，尤其是结算记录和「轮次 → 消息」的对照表：
     * 两局的轮次编号都是从 1 开始的，不清的话下一局的第 1 轮会对上
     * 上一局第 1 轮那条消息，回执就挂错了位置。
     */
    private fun clearCurrentSession() {
        activeStoryResources = StoryResourceSnapshot()
        pendingReply = false
        // 跟着卡走，卡清了它也得清 —— 留着会让下一局拿上一张卡的图标去画状态栏
        savedPresentations = emptyMap()
        hudOrder = emptyList()
        chatBackground = null
        sessionId = null
        headMessageId = null
        lastTurn = 0
        messageIdByTurn.clear()
        persistedReceipts.clear()
        messageTree = MessageTree(emptyList())
        settlementQueue.clear()
        _state.update {
            it.copy(
                transcript = emptyList(),
                settlements = emptyList(),
                restoredReceipts = emptyMap(),
                volumes = emptyList(),
                activeVolumes = emptyList(),
                compacting = false,
                compactionNotice = null,
                card = null,
                cardSummary = null,
                // 这两个跟着卡走，卡清了它们也得清 ——
                // 留着的话会拿上一局的编号去比版本，比出一个不存在的「可同步」
                currentCardId = null,
                currentCardRevision = null,
                // cards 不清：卡库是全局的，换存档不该把卡列表清掉
                turn = ChatTurnState(),
            )
        }
    }

    // ------------------------------------------------------------------
    // 改角色卡
    // ------------------------------------------------------------------

    /** 读某张卡排过的顺序。没排过时是空表。 */
    fun readHudOrder(cardId: Long): List<String> = selectionStore.readHudOrder(cardId)

    /**
     * 记下某张卡的状态栏排列顺序。
     *
     * **不写进卡**：这是「我习惯先看哪几项」的偏好，和卡本身是什么内容无关。
     * 写进卡的话，改个顺序就会让卡升一版，所有正在玩的局都提示「卡改过了」，
     * 而它们的内容其实一个字没变。
     *
     * 所以它只存本地，也不影响任何一局已经记下的数值。
     */
    fun saveHudOrder(cardId: Long, order: List<String>) {
        selectionStore.writeHudOrder(cardId, order)
        // 正在玩的恰好是这张卡时，界面上的顺序要立刻跟着变，不用等下次装载
        if (_state.value.currentCardId == cardId) {
            hudOrder = order
            _state.update { it.copy(hudOrder = order) }
        }
    }

    /** 角色页改完头像后，同步正在使用这张卡的聊天界面。 */
    fun updateActiveAvatar(cardId: Long, fileName: String?) {
        if (_state.value.currentCardId == cardId) {
            _state.update { it.copy(cardAvatar = fileName) }
        }
    }

    /**
     * 换这一局的聊天页背景。传 null 表示去掉，回到默认的那几团色晕。
     *
     * 按存档存，不按卡存：同一张卡开几局，各自可以有不同的氛围。
     * 也不写进卡 —— 背景是「我想看着什么读故事」，和角色是谁无关。
     */
    fun changeChatBackground(fileName: String?) {
        val target = sessionId ?: return
        val previous = chatBackground

        selectionStore.writeChatBackground(target, fileName)
        chatBackground = fileName
        _state.update { it.copy(chatBackground = fileName) }

        // 换掉的那张图没人再用了
        if (previous != fileName) imageStore.delete(previous)
    }

    /**
     * 把当前这一局的卡换成卡库里的最新版。
     *
     * 换完要重新装载一次：卡变了，字段清单、开局值、结算规则都得跟着变。
     * **已有数值保留** —— 换卡只换「基线」，那些已经记下来的变化照样回放，
     * 所以走过的数值不会重来。新卡里多出来的字段会拿到它的初始值。
     *
     * 生成中不给同步：中途换卡会让这一轮按旧卡写的内容配上新卡的状态，
     * 两边对不上。等这一轮结束再同步没有任何损失。
     */
    fun syncCurrentCard() {
        val target = sessionId ?: return
        if (_state.value.turn.isActive) return

        viewModelScope.launch {
            val session = chatStore.loadSession(target) ?: return@launch
            val stored = resolveCard(session) ?: return@launch

            chatStore.syncSessionCard(
                sessionId = target,
                cardJson = stored.rawJson,
                cardId = stored.id,
                cardRevision = stored.revision,
                updatedAt = currentTimeMillis(),
            )
            // 重新装载：卡变了，字段清单和开局值都要重新推导
            chatStore.loadSession(target)?.let { applySession(it) }
            refreshSessions()
        }
    }

    /**
     * 找出某一局用的是卡库里的哪张卡。
     *
     * 优先按 cardId；老存档没有它，就按标题去卡库里找同名的 ——
     * 卡库出现之前开的那些局只有这样才找得回来。
     */
    private suspend fun resolveCard(session: SessionRecord): StoredCard? =
        session.cardId?.let { chatStore.loadCard(it) }
            ?: chatStore.listCards().firstOrNull { it.name == session.title }


    // ------------------------------------------------------------------
    // 备份
    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // 角色卡
    // ------------------------------------------------------------------

    /**
     * 导入一张角色卡。
     *
     * 导入会**清空当前对话**并按卡重置状态栏：卡换了，之前的剧情和数值
     * 都不再对应得上，留着只会让后面的结算基于一堆错的前提去算。
     *
     * 开场消息直接写进对话记录，不调模型 —— 它是卡里现成的文字，
     * 调一次模型既花钱又会把作者写好的开场改掉。
     */
    fun importCard(text: String, onFailure: (CardParseFailure) -> Unit) {
        when (val result = CharacterCardParser.parse(text)) {
            is CardParseResult.Failure -> onFailure(result.code)

            // 导入要写库，所以放到协程里做
            is CardParseResult.Success -> viewModelScope.launch { applyCard(result.card) }
        }
    }


    /**
     * 用卡库里的某一张卡开一局新的。
     *
     * 走的是和导入完全相同的路子（`applyCard`）—— 一枚卡从文件进来还是从库里来，
     * 之后要做的事一模一样，没有第二套逻辑的必要。
     */
    fun startWithCard(
        cardId: Long,
        onStarted: () -> Unit = {},
        onFailure: (CardParseFailure) -> Unit,
    ) {
        viewModelScope.launch {
            val stored = chatStore.loadCard(cardId) ?: return@launch
            when (val parsed = CharacterCardParser.parse(stored.rawJson)) {
                is CardParseResult.Failure -> onFailure(parsed.code)

                is CardParseResult.Success -> {
                    // 记一下刚用过，列表会把它排到最前面
                    chatStore.touchCard(cardId, currentTimeMillis())
                    applyCard(parsed.card)
                    // 存档真正建好后才跳转。读卡或解析失败时留在角色页显示原因，
                    // 不能把用户送进还停留在上一局的聊天页。
                    onStarted()
                }
            }
        }
    }

    private suspend fun applyCard(imported: CharacterCard) {
        // 先清干净再装新的：轮次编号、结算记录、对照表都要归零，
        // 否则新局第 1 轮的回执会挂到旧局第 1 轮那条消息上
        clearCurrentSession()

        card = imported
        val init: CardStateInit? = CardStateInitializer.extract(imported)

        // 没有状态玩法的纯聊天卡：状态栏清空、字段清单也清空。
        // 字段清单为空时结算整个不启用，这是故意的 —— 没有状态栏可算
        schema = init?.schema ?: com.mirage.engine.state.StateSchema(fields = emptyMap())
        // 卡里的初始值也可能带占位，不替换的话状态栏上会直接显示出 {{user}}
        val initialValues = expandMacros(init?.values ?: emptyMap(), imported.name)
        sessionInitialValues = initialValues
        stateStore.reset(initialValues)
        // 🔴 卡自带的结算规则里也写着 {{user}}，不替换的话模型会把这几个字
        // 当成真内容，直接写进状态栏的文字项里
        cardFieldNotes = CardPromptAssembler.settlementRules(imported)
            ?.let { CardMacros.expand(it, CardPromptAssembler.DEFAULT_USER_NAME, imported.name) }
        savedPresentations = CardStateEditor.savedPresentations(imported)
        lastTurn = 0

        // 导卡 = 开新的一局。旧的那一局连着它的消息和变化记录都留在库里，
        // 不删 —— 用户大概还想回去接着玩，而「导入会清空当前对话」
        // 说的是清空界面上这一局，不是把以前玩过的都毁掉
        val now = currentTimeMillis()
        // 卡进库。存档各自带着自己的卡原文，所以卡库只是「我有哪些卡」这份清单，
        // 删掉库里的卡不会影响已经开出来的局
        val cardId = chatStore.saveCard(
            name = imported.name,
            rawJson = imported.rawJsonText(),
            now = now,
        )
        // 刚存进去的那一版就是这一局用的版本。取回来而不是自己算，
        // 是因为「重复导入算不算新版本」这件事由卡库说了算
        val revision = chatStore.loadCard(cardId)?.revision
        activeStoryResources = storyResources.library.value.snapshotFor(cardId)
        val resourceSnapshot = activeStoryResources.encodeOrNull()

        sessionId = chatStore.createSession(
            title = imported.name,
            cardJson = imported.rawJsonText(),
            createdAt = now,
            storyResourcesJson = resourceSnapshot,
        )
        // 记下这一局用的是哪张卡的第几版 —— 之后才能判断它有没有落后
        chatStore.syncSessionCard(
            sessionId = sessionId!!,
            cardJson = imported.rawJsonText(),
            cardId = cardId,
            cardRevision = revision,
            updatedAt = now,
        )
        headMessageId = null
        messageIdByTurn.clear()

        val narrativeCount = CardPromptAssembler.classify(imported.worldBook?.entries ?: emptyList())
            .count { it.purpose == com.mirage.engine.prompt.EntryPurpose.Narrative && it.entry.enabled }

        // 开场消息末尾常常跟着一整段初始数值和一个状态面板占位标签。
        // 不清掉的话：用户会看见一坨 JSON 贴在开场白后面；更麻烦的是它留在聊天记录里，
        // 模型每轮都看到「上一条就长这样」，于是开始照着写，正文里冒出状态块
        val opening = CardMacros.expand(
            text = CardTextSanitizer.stripStatusBlocks(imported.firstMessage),
            userName = CardPromptAssembler.DEFAULT_USER_NAME,
            charName = imported.name,
        )
        // 开场消息也要落库。不落的话重开 App 看到的是一局没有开头的对话，
        // 而且模型拿到的历史里也缺了这一段
        // （落完之后会刷新存档列表，新的一局要立刻出现在列表里）
        val openingEntry = if (opening.isEmpty()) {
            null
        } else {
            persistAndBuildEntry(fromUser = false, text = opening, turn = null)
        }

        _state.update { current ->
            current.copy(
                transcript = listOfNotNull(openingEntry),
                settlements = emptyList(),
                display = displayProfileOf(initialValues),
                hudOrder = hudOrder,
                card = imported,
                cardSummary = CardSummary(
                    name = imported.name,
                    narrativeEntryCount = narrativeCount,
                    stateFieldCount = schema.fields.size,
                    noteCount = init?.notes?.size ?: 0,
                    hasSettlementRules = CardPromptAssembler.settlementRules(imported) != null,
                ),
                currentCardRevision = revision,
                currentCardId = cardId,
                currentSessionId = sessionId,
            )
        }
        appSettings.dismissIssue()
        refreshSessions()
    }

    /**
     * 构造器。
     *
     * 手写而不是用生成式写法，是为了避免依赖较新的辅助接口 ——
     * 这一层换成依赖注入框架后会整体删掉，不值得为它引入不确定性。
     */
    /**
     * 状态栏每一项画成什么样。
     *
     * 先按命名猜一遍，再把用户自己定过的盖上去 —— 猜是兜底，用户说了算。
     */
    private fun displayProfileOf(values: Map<String, StateValue>): StateDisplayProfile =
        StateDisplayInference.infer(values, schema).overriddenBy(savedPresentations)

    /** 把一张状态栏里的占位换成真名字。 */
    private fun expandMacros(values: Map<String, StateValue>, charName: String) =
        CardMacros.expand(values, CardPromptAssembler.DEFAULT_USER_NAME, charName)

    /** 把卡的概况整理成界面要显示的那几个数字。 */
    private fun summaryOf(source: CharacterCard, stateFieldCount: Int, noteCount: Int) = CardSummary(
        name = source.name,
        narrativeEntryCount = CardPromptAssembler.classify(source.worldBook?.entries ?: emptyList())
            .count { it.purpose == EntryPurpose.Narrative && it.entry.enabled },
        stateFieldCount = stateFieldCount,
        noteCount = noteCount,
        hasSettlementRules = CardPromptAssembler.settlementRules(source) != null,
    )

    private companion object {
        /** 没导卡时这一局的名字。 */
        const val UNTITLED_SESSION = "未命名"
    }

    class Factory(private val container: MirageContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = ChatViewModel(
            chatClient = container.chatClient,
            credentialStore = container.credentialStore,
            selectionStore = container.selectionStore,
            appSettings = container.appSettings,
            cardLibrary = container.cardLibrary,
            storyCatalog = container.storyCatalog,
            storyResources = container.storyResources,
            settlementCoordinator = container.settlementCoordinator,
            summaryCoordinator = container.summaryCoordinator,
            chatStore = container.chatStore,
            imageStore = container.imageStore,
        ) as T
    }
}
