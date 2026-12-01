package com.mirage.engine.state

/**
 * 状态栏上各项的排列顺序。
 *
 * 这个顺序**只存在本地**，不写进角色卡：它纯属「我习惯先看哪几项」的偏好，
 * 换一台设备重新排一遍就行，没必要为它给卡升一个版本、还让所有正在玩的局
 * 都提示「卡改过了」。
 *
 * ## 为什么不能只照着存的顺序排
 *
 * 存下来的顺序是某一时刻的清单。之后卡里加了新项、或者删了旧项，
 * 存的那份就和现在对不上了。所以这里要处理三种情况：
 *
 * - 存过、现在还有的 → 按存的顺序，这是用户的意思；
 * - 存过、现在没了 → 跳过，不然会在状态栏上留一个空位；
 * - 没存过（新加的） → 排在后面，内部按名字排，位置稳定不会每次乱跳。
 */
object HudOrder {

    /**
     * 把现在的各项按存下来的顺序排好。
     *
     * @param paths 现在状态栏上有哪些项。
     * @param saved 用户排过的顺序。空表表示没排过，这时按名字排。
     * @return 排好的完整清单，长度和 [paths] 一致。
     */
    fun arrange(paths: Collection<String>, saved: List<String>): List<String> {
        val available = paths.toSet()

        // 存过的那些按存的顺序，去掉已经不存在的
        val ordered = saved.filter { it in available }
        val seen = ordered.toSet()

        // 剩下的按名字排。不能沿用它们原本的先后 —— 那取决于卡里写的顺序，
        // 而卡是会被改的，改完之后没排过的那几项就可能整体挪位置
        val rest = available.filter { it !in seen }.sorted()

        return ordered + rest
    }
}
