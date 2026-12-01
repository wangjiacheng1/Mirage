package com.mirage.engine.card

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * 卡上属于我们自己的那一小块附加信息。
 *
 * 现在只放头像文件名。它不能写进卡的正常字段 —— 那些字段是公认的格式，
 * 塞自己的东西进去，这张卡拿到别处就变样了。
 *
 * 放在 `extensions.mirage` 里：`extensions` 本来就是留给各家放自己东西的地方，
 * 各占一格互不干扰，而且读卡的那一套会原样保留它。
 *
 * ## 为什么只存文件名不存图片本身
 *
 * 把图片编码进卡会让卡变大几十倍，而卡是要被导出、发给别人的。
 * 图片存在本机（见界面层的图片存放），卡里只记一个名字 ——
 * 换台设备图没跟过来，就退回显示首字，不影响别的。
 */
object CardExtras {

    /** `extensions` 里属于我们的那一格。 */
    private const val OURS = "mirage"

    /** 头像文件名的键。 */
    private const val AVATAR = "avatar"

    /** 读头像文件名。没设过时返回 null。 */
    fun avatarOf(card: CharacterCard): String? {
        val body = (card.raw["data"] as? JsonObject) ?: card.raw
        val ours = (body["extensions"] as? JsonObject)?.get(OURS) as? JsonObject ?: return null
        return (ours[AVATAR] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
    }

    /**
     * 写头像文件名，返回新的卡原文文本。原文读不出来时返回 null。
     *
     * @param fileName 传 null 表示去掉头像。
     *
     * 一层层以原来那份为底重建，只换我们那一格 ——
     * 卡上别的东西（包括 `extensions` 里别家的格子）一个字节不动。
     */
    fun withAvatar(card: CharacterCard, fileName: String?): String {
        val root = card.raw
        val hasDataWrapper = root["data"] is JsonObject
        val body = (root["data"] as? JsonObject) ?: root
        val extensions = body["extensions"] as? JsonObject
        val ours = extensions?.get(OURS) as? JsonObject

        val newOurs = buildJsonObject {
            ours?.forEach { (key, value) -> if (key != AVATAR) put(key, value) }
            if (fileName != null) put(AVATAR, JsonPrimitive(fileName))
        }
        val newExtensions = buildJsonObject {
            extensions?.forEach { (key, value) -> if (key != OURS) put(key, value) }
            put(OURS, newOurs)
        }
        val newBody = buildJsonObject {
            body.forEach { (key, value) -> if (key != "extensions") put(key, value) }
            put("extensions", newExtensions)
        }

        val newRoot = if (!hasDataWrapper) {
            newBody
        } else {
            buildJsonObject {
                root.forEach { (key, value) -> if (key != "data") put(key, value) }
                put("data", newBody)
            }
        }
        return CardEditor.encode(newRoot)
    }
}
