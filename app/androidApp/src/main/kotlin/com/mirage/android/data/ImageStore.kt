package com.mirage.android.data

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * 存用户自己选的图片：角色头像、聊天页背景、自定义图标。
 *
 * ## 为什么要复制一份，不直接记住用户选的那个地址
 *
 * 系统给的那个地址是**临时通行证**，重启之后就失效了，而且用户在相册里
 * 删掉或移动那张图，我们这边就变成一个指向空处的地址。
 * 所以选图的当下就把内容复制进 App 自己的目录，之后只认我们这份。
 *
 * ## 为什么只在别处记文件名，不记完整路径
 *
 * App 的私有目录在不同设备、不同安装之间路径不一样（重装、换机、
 * 系统升级都可能变）。存完整路径的话，换个环境那张图就找不到了。
 * 存文件名，用的时候再拼出当前的目录，这样才稳。
 */
class ImageStore(context: Context) {

    private val root = File(context.applicationContext.filesDir, DIR_NAME)

    /**
     * 把用户选的图片复制进来，返回文件名。复制失败时返回 null。
     *
     * @param prefix 文件名前缀，用来区分这张图是干什么的（头像 / 背景 / 图标）。
     *
     * 文件名带一个时间戳：同一个用途换了新图时，**不能沿用同一个文件名** ——
     * 界面是按文件名判断「要不要重新读这张图」的，名字没变就不会刷新，
     * 换了图界面上还是旧的那张。
     */
    fun save(uri: Uri, prefix: String, context: Context): String? = runCatching {
        if (!root.exists()) root.mkdirs()
        val name = "$prefix-${System.currentTimeMillis()}"
        val target = File(root, name)

        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: return null

        name
    }.getOrNull()

    /**
     * 按文件名取出这张图的位置。文件不在了返回 null。
     *
     * 要判断存在与否：用户可能清过 App 数据，而记着文件名的那一头还在 ——
     * 不判断的话界面会去读一个不存在的文件，画出一块空白。
     */
    fun resolve(name: String?): File? {
        if (name.isNullOrBlank()) return null
        val file = File(root, name)
        return if (file.exists()) file else null
    }

    /** 给复制出的卡单独存一份头像，删其中一张不影响另一张。 */
    suspend fun copyAvatar(name: String?): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (name == null || File(name).name != name || !name.startsWith("$PREFIX_AVATAR-")) return@withContext null
        val source = resolve(name)?.takeIf { it.isFile } ?: return@withContext null
        val target = File(root, "$PREFIX_AVATAR-${java.util.UUID.randomUUID()}")
        runCatching { source.copyTo(target); target.name }.getOrElse {
            target.delete()
            null
        }
    }

    /** 删掉一张不再用的图。删不掉也不报错 —— 它只是占点地方，不影响使用。 */
    fun delete(name: String?) {
        if (name.isNullOrBlank()) return
        runCatching { File(root, name).delete() }
    }

    companion object {
        private const val DIR_NAME = "images"

        /** 角色头像。 */
        const val PREFIX_AVATAR = "avatar"

        /** 聊天页背景。 */
        const val PREFIX_BACKGROUND = "bg"

        /** 状态栏上的自定义图标。 */
        const val PREFIX_ICON = "icon"
    }
}
