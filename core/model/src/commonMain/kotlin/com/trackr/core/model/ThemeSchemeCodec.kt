package com.trackr.core.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.random.Random

/**
 * 主题方案的导入 / 导出。
 *
 * 导出的是给人看、给 AI 改的 JSON 模板：颜色写成 `#RRGGBB`，每个角色在 `hints` 里附一句用途说明
 * （哪个是背景色、哪个是按钮色、哪个是边框线条）。
 *
 * 导入认三种写法：本应用导出的 JSON；aShellYou 的 `.ashellyoucolorscheme` 明文（角色名相同，字段平铺在顶层，
 * 用 `isDarkTheme` 标深浅）；以及后者 zlib + Base64 编码后的形式。角色给不全也行，缺的渲染时补齐。
 */
object ThemeSchemeCodec {

    private const val FORMAT = "trackr-theme"
    private const val VERSION = 1
    private const val MAX_NAME_LENGTH = 40
    private val REQUIRED_ROLES = listOf(ThemeRole.Primary.key, ThemeRole.Background.key)

    @OptIn(ExperimentalSerializationApi::class)
    private val prettyJson = Json { prettyPrint = true; prettyPrintIndent = "  " }
    private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }
    private val base64Lenient = Base64.Default.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)

    /** 导出成 JSON 模板；只写这套方案里有的角色，顺序固定，AI 改起来好对照 */
    fun export(scheme: ThemeScheme): String {
        val roles = ThemeRole.entries.filter { scheme.colors.containsKey(it.key) }
        val json = buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION)
            put("name", scheme.name)
            put("isDark", scheme.isDark)
            put("colors", buildJsonObject { roles.forEach { put(it.key, hex(scheme.colors.getValue(it.key))) } })
            put("hints", buildJsonObject { roles.forEach { put(it.key, it.hint) } })
        }
        return prettyJson.encodeToString(JsonObject.serializer(), json)
    }

    /**
     * 解析导入的内容。失败时 [Result] 里是带中文说明的异常，页面直接显示。
     *
     * @param fallbackName 文件里没写名字时用的名字（一般是文件名）
     */
    fun parse(text: String, fallbackName: String? = null): Result<ThemeScheme> = runCatching {
        val root = decodeJson(text) ?: throw IllegalArgumentException("不是可识别的主题文件（既不是 JSON，也不是 aShellYou 的编码格式）")
        val source = root["colors"] as? JsonObject ?: root
        val colors = buildMap {
            ThemeRole.entries.forEach { role -> parseColor(source[role.key])?.let { put(role.key, it) } }
        }
        val missing = REQUIRED_ROLES.filterNot { it in colors }
        require(missing.isEmpty()) { "缺少必要的颜色：${missing.joinToString("、")}" }
        ThemeScheme(
            id = Random.nextLong().toULong().toString(16),
            name = readName(root) ?: fallbackName?.substringBeforeLast('.')?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_NAME_LENGTH)
                ?: "导入的主题",
            isDark = readIsDark(root) ?: isDarkByLuminance(colors.getValue(ThemeRole.Background.key)),
            colors = colors,
        )
    }

    private fun decodeJson(text: String): JsonObject? {
        val trimmed = text.trim().removePrefix("\uFEFF")
        val jsonText = if (trimmed.startsWith("{")) trimmed else decodeZlibBase64(trimmed) ?: return null
        return runCatching { lenientJson.parseToJsonElement(jsonText) }.getOrNull() as? JsonObject
    }

    private fun decodeZlibBase64(encoded: String): String? {
        // aShellYou 用 URL 安全的 Base64（- 和 _），可能没有结尾的 =
        val clean = encoded.filterNot { it.isWhitespace() }.replace('-', '+').replace('_', '/')
        val bytes = runCatching { base64Lenient.decode(clean) }.getOrNull() ?: return null
        return Zlib.inflate(bytes)?.decodeToString()
    }

    private fun readName(root: JsonObject): String? =
        (root["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_NAME_LENGTH)

    private fun readIsDark(root: JsonObject): Boolean? =
        ((root["isDark"] ?: root["isDarkTheme"]) as? JsonPrimitive)?.booleanOrNull

    /** `#RRGGBB` / `RRGGBB` / `#AARRGGBB` / `AARRGGBB` 或数字；认不出的给 null */
    private fun parseColor(element: JsonElement?): Int? {
        val primitive = element as? JsonPrimitive ?: return null
        val raw = primitive.content.trim().removePrefix("#")
        val value = if (primitive.isString) {
            raw.takeIf { (it.length == 6 || it.length == 8) && it.all { c -> c.digitToIntOrNull(16) != null } }?.toLongOrNull(16)
        } else {
            primitive.content.toLongOrNull()
        }
        return when {
            value == null || value < 0 || value > 0xFFFFFFFFL -> null
            value <= 0xFFFFFF -> (0xFF000000L or value).toInt()
            else -> value.toInt()
        }
    }

    private fun isDarkByLuminance(argb: Int): Boolean {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0 < 0.5
    }

    /** 不透明写 6 位，带透明度写 8 位 */
    private fun hex(argb: Int): String {
        val digits = argb.toUInt().toString(16).padStart(8, '0').uppercase()
        return "#" + if (digits.startsWith("FF")) digits.substring(2) else digits
    }
}
