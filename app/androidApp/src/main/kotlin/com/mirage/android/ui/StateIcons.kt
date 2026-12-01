package com.mirage.android.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.mirage.android.R

/**
 * 状态栏那一行可以挑的图标。
 *
 * 卡里只存一个代号（`hp`、`location` 这类），图片本身不进卡 ——
 * 卡会被导出、拿到别处去，往里塞图片既让文件变大，别人也不认识。
 *
 * **要加新图标就在这里补一项**：放一张图进 `drawable-xhdpi`，
 * 加一条文案，在这里加一个枚举值。别的地方不用改 ——
 * 选择面板和状态栏都是照着这份清单渲染的。
 *
 * 代号一旦用了就不要改：卡里存的就是它，改了之后老卡上那一项的图标会变成空的。
 */
enum class StateIcon(
    /** 存进卡里的代号。 */
    val code: String,
    @DrawableRes val drawable: Int,
    @StringRes val label: Int,
) {
    Hp("hp", R.drawable.icon_red_hp, R.string.icon_name_hp),
    Favorability("favorability", R.drawable.icon_yellow_favorability, R.string.icon_name_favorability),
    Location("location", R.drawable.icon_green_location, R.string.icon_name_location),
    Inventory("inventory", R.drawable.icon_blue_inventory, R.string.icon_name_inventory),
    ;

    companion object {
        /** 按代号找图标。认不出来的代号返回 null —— 可能是别的版本存进去的。 */
        fun of(code: String?): StateIcon? = code?.let { wanted ->
            entries.firstOrNull { it.code == wanted }
        }

        /**
         * 用户自己传的图，代号带这个前缀。
         *
         * 加前缀是为了和内置图标分开:内置的是固定几个词,用户传的是文件名,
         * 不分开的话,以后新增一个内置图标万一和某人的文件名撞了,他那张图就被顶掉了。
         */
        const val CUSTOM_PREFIX = "file:"

        /** 这个代号指的是用户自己传的图吗。 */
        fun isCustom(code: String?): Boolean = code?.startsWith(CUSTOM_PREFIX) == true

        /** 从代号里取出文件名。不是自定义图标时返回 null。 */
        fun fileNameOf(code: String?): String? =
            if (isCustom(code)) code!!.removePrefix(CUSTOM_PREFIX) else null

        /** 把文件名包成代号。 */
        fun codeOf(fileName: String): String = CUSTOM_PREFIX + fileName
    }
}
