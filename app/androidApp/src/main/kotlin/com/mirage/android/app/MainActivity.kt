package com.mirage.android.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mirage.android.page.chat.ChatViewModel
import com.mirage.android.ui.theme.AmbientBackground
import com.mirage.android.ui.theme.MirageTheme

/**
 * 唯一的界面宿主。
 *
 * 页面切换由底部三个页签负责（见 `MainTabs`），所以这里不引入导航组件 ——
 * 页签之间是平级关系，没有返回栈，多一套导航规则纯属负担。
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 让内容铺到状态栏和导航栏底下，两条系统栏变透明。
        //
        // 🔴 这一句是必须的，不是为了好看：启动壳主题给状态栏的底色是**黑的**，
        // 不铺上去的话，顶上那条就是一块固定的黑，App 换成浅色主题之后
        // 图标也跟着变深 —— 深图标配黑底，整条看起来就是全黑的。
        //
        // 铺上去之后那条的底色就是 App 自己的背景，深浅跟着主题走。
        // 各个页面本来就有 statusBarsPadding / navigationBarsPadding，
        // 内容不会被系统栏压住。
        enableEdgeToEdge()
        val container = (application as MirageApp).container

        setContent {
            // 状态持有者交给宿主管理，这样旋转屏幕时进行中的请求不会被打断。
            // 提到主题外面是为了读到「用哪套配色」—— 那是界面状态的一部分
            val chatViewModel: ChatViewModel = viewModel(
                factory = ChatViewModel.Factory(container),
            )
            val state by chatViewModel.state.collectAsState()

            MirageTheme(mode = state.themeMode) {
                // 背景画在最底下，上面的卡片都是半透明的，会把它透出来
                AmbientBackground {
                    MainTabs(viewModel = chatViewModel)
                }
            }
        }
    }
}
