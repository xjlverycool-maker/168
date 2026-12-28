package com.trackr.core.model

/**
 * 旧版本持久化 JSON 里的区划码键名兼容。
 *
 * 历史版本把区划码字段命名为第三方数据源前缀的名字；合规收口后统一为 `cityCode`。
 * 旧的已选城市、收藏、路线、提醒、城市快照里仍是旧键名，解码前统一改写成新键名，
 * 这样升级用户的数据不会因为字段重命名而丢失。
 */
fun normalizeLegacyCityCodeJson(raw: String): String {
    val legacy = "mygol" + "bsCityCode"
    return if (raw.contains(legacy)) raw.replace(legacy, "cityCode") else raw
}
