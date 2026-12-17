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
import com.mirage.android.page.chat.BackupViewModel
import com.mirage.android.page.chat.ChatViewModel
import com.mirage.android.page.character.StoryResourcesViewModel
import com.mirage.android.page.character.CharacterViewModel
import com.mirage.android.page.story.StoryViewModel
import com.mirage.android.page.settings.SettingsViewModel
import com.mirage.android.ui.theme.AmbientBackground
import com.mirage.android.ui.theme.MirageTheme

/**
 * 唯一的界面宿主。
 *
 * 页面位置统一由 `AppNavigationState` 记录，`MainTabs` 负责把当前页面画出来。
 * 现在只有主 Tab、聊天流程和少量角色页面，直接列清页面类型比再引入一套导航组件直观。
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
            // 各个功能的状态持有者交给宿主管理，旋转屏幕时不会重建它们。
            // 提到主题外面是为了读到「用哪套配色」—— 那是界面状态的一部分
            val chatViewModel: ChatViewModel = viewModel(
                factory = ChatViewModel.Factory(container),
            )
            val settingsViewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(container, chatViewModel::refreshContextUsage),
            )
            val backupViewModel: BackupViewModel = viewModel(
                factory = BackupViewModel.Factory(container, onImported = chatViewModel::refreshStories),
            )
            val characterViewModel: CharacterViewModel = viewModel(
                factory = CharacterViewModel.Factory(container),
            )
            val storyViewModel: StoryViewModel = viewModel(
                factory = StoryViewModel.Factory(container),
            )
            val storyResourcesViewModel: StoryResourcesViewModel = viewModel(
                factory = StoryResourcesViewModel.Factory(container),
            )
            val settingsState by settingsViewModel.state.collectAsState()

            MirageTheme(mode = settingsState.themeMode) {
                // 背景画在最底下，上面的卡片都是半透明的，会把它透出来
                AmbientBackground {
                    MainTabs(
                        viewModel = chatViewModel,
                        backupViewModel = backupViewModel,
                        settingsViewModel = settingsViewModel,
                        characterViewModel = characterViewModel,
                        storyViewModel = storyViewModel,
                        storyResourcesViewModel = storyResourcesViewModel,
                    )
                }
            }
        }
    }
}
