package com.mirage.android.app

import android.content.Context
import com.mirage.engine.credential.AndroidKeystoreCredentialStore
import com.mirage.engine.credential.CredentialStore
import com.mirage.engine.llm.ChatCompletionClient
import com.mirage.engine.net.createAndroidTransport
import com.mirage.engine.settlement.SettlementCoordinator
import com.mirage.engine.summary.SummaryCoordinator
import com.mirage.engine.store.ChatStore
import com.mirage.engine.store.createRoomChatStore
import com.mirage.android.config.AppSwitches
import com.mirage.android.data.SelectionStore
import com.mirage.android.data.StoryResourceStore
import com.mirage.android.data.ImageStore

/**
 * 把各个组件装配起来。
 *
 * 现在用手写装配而不是引入依赖注入框架：当前只有一个界面、两个对象，
 * 框架带来的配置量比它省下的还多，而且多一层间接会让「这个对象到底是怎么来的」
 * 变得不直观。在结构还没稳定的阶段，直观比省代码重要。
 * 等界面和依赖多起来再换，调用方不受影响。
 *
 * 整个应用只建一份：底层网络客户端持有连接池，重复创建会浪费连接。
 */
class MirageContainer(context: Context, debugBuild: Boolean) {

    /** 记住上次选过的接入点与模型名。非机密，不走加密通道。 */
    val selectionStore: SelectionStore = SelectionStore(context)
    val storyResourceStore = StoryResourceStore(context)

    /** 凭据存放。交给系统密钥库保护，我们自己拿不到密钥材料。 */
    val credentialStore: CredentialStore = AndroidKeystoreCredentialStore(context)

    /**
     * 对话客户端。
     *
     * 诊断输出只在调试构建下开启。
     */
    val chatClient: ChatCompletionClient = ChatCompletionClient(
        createAndroidTransport(
            enableLogging = debugBuild && AppSwitches.ENABLE_NETWORK_LOG_IN_DEBUG,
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
}
