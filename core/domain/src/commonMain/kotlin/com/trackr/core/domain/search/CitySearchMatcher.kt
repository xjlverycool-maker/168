package com.trackr.core.domain.search

/**
 * 城市模糊搜索（汉字 / 全拼 / 首字母缩写）的纯领域匹配与相关度分层。
 *
 * 数据源经 [TransitProviderCoordinator.getSupportedCities] 用 [CityPinyinCatalog] 补全驼峰拼音后，
 * `pinyin` 形如 "XiAnShi" / "BeiLinQu"，其大写字母即首字母缩写（"xas" / "blq"）。
 * UI 态与 Composable 只调用本对象，不在界面层写匹配规则。
 */
object CitySearchMatcher {

    /** 从驼峰全拼提取小写首字母缩写；全小写输入返回空串。 */
    fun initialsOf(camelPinyin: String): String =
        camelPinyin.filter { it in 'A'..'Z' }.lowercase()

    /**
     * 返回匹配相关度等级，数值越小越靠前；99 = 不匹配。
     * 1 精确（城市名/全拼/首字母） > 2 前缀 > 3 包含 > 4 上级地级市或省份包含。
     */
    fun rank(
        query: String,
        cityName: String,
        pinyin: String,
        prefecture: String?,
        province: String
    ): Int {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return 0
        val name = cityName.lowercase()
        val full = pinyin.lowercase()
        val initials = initialsOf(pinyin)
        val pref = prefecture.orEmpty().lowercase()
        val prov = province.lowercase()
        return when {
            name == q || full == q || initials == q -> 1
            name.startsWith(q) || full.startsWith(q) || initials.startsWith(q) -> 2
            name.contains(q) || full.contains(q) || initials.contains(q) -> 3
            pref.contains(q) || prov.contains(q) -> 4
            else -> 99
        }
    }

    fun matches(
        query: String,
        cityName: String,
        pinyin: String,
        prefecture: String?,
        province: String
    ): Boolean = rank(query, cityName, pinyin, prefecture, province) != 99
}
