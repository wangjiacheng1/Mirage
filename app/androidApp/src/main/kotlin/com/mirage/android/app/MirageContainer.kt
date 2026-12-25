package com.mirage.android.app

import android.content.Context
import com.mirage.engine.credential.AndroidKeystoreCredentialStore
import com.mirage.engine.credential.CredentialStore
import com.mirage.engine.llm.ChatCompletionClient
import com.mirage.engine.llm.ModelCatalogClient
import com.mirage.engine.net.createAndroidTransport
import com.mirage.engine.net.createAndroidHttpClient
import com.mirage.engine.net.androidTransportLog
import com.mirage.engine.net.TransportLog
import com.mirage.engine.settlement.SettlementCoordinator
import com.mirage.engine.summary.SummaryCoordinator
import com.mirage.engine.store.ChatStore
import com.mirage.engine.store.createRoomChatStore
import com.mirage.android.config.AppSwitches
import com.mirage.android.data.SelectionStore
import com.mirage.android.data.AppSettingsRepository
import com.mirage.android.data.CardLibraryRepository
import com.mirage.android.data.StoryCatalogRepository
import com.mirage.android.data.StoryResourceStore
import com.mirage.android.data.StoryResourcesRepository
import com.mirage.android.data.ModelCatalogStore
import com.mirage.android.data.ImageStore

/**
 * 把各个组件装配起来。
 *
 * 现在用手写装配而不是引入依赖注入框架：每个被共享的对象都在这里直接创建，
 * 不需要再翻一层配置才能知道「这个对象到底是怎么来的」
 * 变得不直观。在结构还没稳定的阶段，直观比省代码重要。
 * 等界面和依赖多起来再换，调用方不受影响。
 *
 * 整个应用只建一份：底层网络客户端持有连接池，重复创建会浪费连接。
 */
class MirageContainer(context: Context, debugBuild: Boolean) {

    /** 记住上次选过的接入点与模型名。非机密，不走加密通道。 */
    val selectionStore: SelectionStore = SelectionStore(context)
    private val storyResourceStore = StoryResourceStore(context)

    /** 公共资源库的唯一共享状态。角色页编辑和聊天页开新局都走这里。 */
    val storyResources = StoryResourcesRepository(storyResourceStore)

    /** 凭据存放。交给系统密钥库保护，我们自己拿不到密钥材料。 */
    val credentialStore: CredentialStore = AndroidKeystoreCredentialStore(context)

    /** 全局模型、叙事与主题设置的唯一共享状态。 */
    val appSettings = AppSettingsRepository(selectionStore, credentialStore)

    /** 普通 JSON 与流式生成共用一份连接池；两种响应解析各自独立。 */
    private val httpClient = createAndroidHttpClient()

    /** 主动拉取当前供应商的模型目录，只在用户打开或刷新选择器时调用。 */
    val modelCatalogClient = ModelCatalogClient(
        client = httpClient,
        log = if (debugBuild && AppSwitches.ENABLE_NETWORK_LOG_IN_DEBUG) {
            androidTransportLog()
        } else {
            TransportLog.Disabled
        },
    )
    val modelCatalogStore = ModelCatalogStore(context)

    /**
     * 对话客户端。
     *
     * 诊断输出只在调试构建下开启。
     */
    val chatClient: ChatCompletionClient = ChatCompletionClient(
        createAndroidTransport(
            enableLogging = debugBuild && AppSwitches.ENABLE_NETWORK_LOG_IN_DEBUG,
            client = httpClient,
        ),
    )

    /**
     * 结算执行器。
     *
     * 复用同一个对话客户端：两条通道（正文、结算）底层是同一种调用，
     * 各建一套只会多出一份连接池和一份需要单独维护的解析逻辑。
     */
    val settlementCoordinator: SettlementCoordinator = SettlementCoordinator(chatClient)

    /**
     * 摘要压缩执行器。
     *
     * 同样复用那个对话客户端 —— 它和结算一样是「发一次、把文字收回来」，
     * 没有任何理由再建一套。
     */
    val summaryCoordinator: SummaryCoordinator = SummaryCoordinator(chatClient)

    /** 用户自己选的图片:头像、聊天页背景、自定义图标。只存本机。 */
    val imageStore: ImageStore = ImageStore(context)

    /** 存档读写。角色卡、对话记录、状态栏变化都从这里进出数据库。 */
    val chatStore: ChatStore = createRoomChatStore(context)

    /** 角色库的唯一共享刷新入口，角色编辑和会话卡同步都发布到这里。 */
    val cardLibrary = CardLibraryRepository(chatStore)

    /** 给故事页发布的目录列表，不持有当前会话的内部状态。 */
    val storyCatalog = StoryCatalogRepository()
}
