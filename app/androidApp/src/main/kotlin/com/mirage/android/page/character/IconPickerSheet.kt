package com.mirage.android.page.character

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.data.ImageStore
import com.mirage.android.ui.StateIcon
import com.mirage.android.ui.StateIconImage
import com.mirage.android.ui.theme.MirageColors


/**
 * 挑状态栏图标的底部面板。
 *
 * 选中要点「确定」才算数，点了就关。这样误点一下不会直接改掉。
 *
 * 面板里有什么图标，由 [StateIcon] 那份清单决定 —— 要加图标只改那里。
 *
 * @param fieldName 显示在副标题里，告诉用户正在给哪一项挑图标。
 * @param current 当前用的图标代号。内置的是 `hp` 这类词，自己传的是 `file:xxx`。
 * @param onConfirm 选好了。传 null 表示这一项不放图标。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconPickerSheet(
    fieldName: String,
    current: String?,
    onConfirm: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var picked by remember { mutableStateOf(current) }
    val sheetState = rememberModalBottomSheetState()
    val context = LocalContext.current
    var uploadFailed by remember { mutableStateOf(false) }

    // 传进来的图直接选中：用户刚挑完一张图，当然是想用它
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val saved = ImageStore(context).save(uri, ImageStore.PREFIX_ICON, context)
        if (saved == null) uploadFailed = true else picked = StateIcon.codeOf(saved)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MirageColors.Background,
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(
                text = stringResource(R.string.icon_picker_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MirageColors.TextPrimary,
            )
            Text(
                text = stringResource(R.string.icon_picker_subtitle, fieldName),
                style = MaterialTheme.typography.bodyMedium,
                color = MirageColors.TextSecondary,
                modifier = Modifier.padding(top = 4.dp, bottom = 20.dp),
            )

            // 一行放四个。图标不多，不分类 —— 分类反而要为每类想一个名字，
            // 而有些图标哪一类都能算
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 第一格是「不放图标」。不给这个选项的话，选错了就撤不掉
                IconCell(
                    selected = picked == null,
                    label = stringResource(R.string.card_edit_state_icon_none),
                    code = null,
                    onClick = { picked = null },
                    modifier = Modifier.weight(1f),
                )
                StateIcon.entries.take(3).forEach { icon ->
                    IconCell(
                        selected = picked == icon.code,
                        label = stringResource(icon.label),
                        code = icon.code,
                        onClick = { picked = icon.code },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 放不下的那些另起一行。清单变长时这里要跟着调
            if (StateIcon.entries.size > 3) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StateIcon.entries.drop(3).forEach { icon ->
                        IconCell(
                            selected = picked == icon.code,
                            label = stringResource(icon.label),
                            code = icon.code,
                            onClick = { picked = icon.code },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // 自己传过的那张也摆出来，不然选完没地方看见它选中没有
                    if (StateIcon.isCustom(picked)) {
                        IconCell(
                            selected = true,
                            label = stringResource(R.string.icon_name_custom),
                            code = picked,
                            onClick = {},
                            modifier = Modifier.weight(1f),
                        )
                    }
                    // 补满一行，剩下的格子留空，图标才不会被拉宽
                    val used = (StateIcon.entries.size - 3) + if (StateIcon.isCustom(picked)) 1 else 0
                    repeat((4 - used).coerceAtLeast(0)) {
                        Box(modifier = Modifier.weight(1f))
                    }
                }
            }

            // 上传自己的一张图。用虚线框，和上面那排实心的图标区分开 ——
            // 它不是「再选一个已有图标」，而是「加一个新的进来」
            UploadRow(
                onClick = { picker.launch("image/*") },
                modifier = Modifier.padding(top = 20.dp),
            )

            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MirageColors.TextPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp, bottom = 16.dp)
                    .clickable { onConfirm(picked) },
            ) {
                Text(
                    text = stringResource(R.string.icon_picker_confirm),
                    style = MaterialTheme.typography.titleMedium,
                    // 底色是正文色，字要用页面底色 —— 两边一起翻才在深色下看得见
                    color = MirageColors.Background,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 15.dp),
                )
            }
        }
    }
}

/**
 * 「上传自定义图标」那一行。
 *
 * 用虚线框和上面那排图标区分开：它不是「再选一个已有的」，而是「加一个新的进来」。
 */
@Composable
private fun UploadRow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, MirageColors.Divider),
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.icon_up_arrow),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                // 外框大一圈加内边距：图标本身不带留白，按尺寸直接贴会被切
                modifier = Modifier.size(30.dp).padding(7.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.icon_picker_upload),
                style = MaterialTheme.typography.bodyMedium,
                color = MirageColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.icon_picker_upload_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MirageColors.TextTertiary,
            )
        }
    }
}

/** 面板里的一格：圆形图标 + 名字，选中时套一圈边。 */
@Composable
private fun IconCell(
    selected: Boolean,
    label: String,
    code: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(58.dp)
                .border(
                    width = if (selected) 2.dp else 0.dp,
                    color = if (selected) MirageColors.Accent else MirageColors.Background,
                    shape = RoundedCornerShape(16.dp),
                )
                .padding(6.dp),
        ) {
            if (code != null) {
                StateIconImage(
                    code = code,
                    size = 38.dp,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .padding(3.dp)
                        .background(MirageColors.SurfaceVariant, CircleShape),
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MirageColors.TextPrimary else MirageColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
