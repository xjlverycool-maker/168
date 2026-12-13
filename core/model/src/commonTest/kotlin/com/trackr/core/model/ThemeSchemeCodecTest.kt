package com.trackr.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ThemeSchemeCodecTest {

    private val flatJson = """
        {"id":7,"name":"  平铺方案  ","primary":"B69AE0","background":"#f8f5fc","surface":"FFFFFF",
         "outline":"B5A2C5","unknownField":"x","isDarkTheme":true,"createdAt":1796628554725}
    """.trimIndent()

    /** aShellYou 的 `.ashellyoucolorscheme`：zlib + Base64（URL 安全），动态 Huffman */
    private val encoded = "eNpNjjFOwzAYhe_yZg-xEzuNt6QkcwfU_Sc1YLVx0B9nqFCldkMcgJ2NK3Agcg7kDoU3fu_T03tFoMHB4uf9azlflo_v5fMNAn66I97fP7tURp6dwAv7gfgIi8ZUdZtBYAybG1SVLIocN289hkg-OIZFUeXaNBB4oH7_xOMcdrCQpVSyu840_3mXtXWnITDN_Eh9eidbuVJlUud48CGhRtdqrf_QlthTiLAwSucm7U49-wEW2TUQ6NlRdLs6wsqyMkattC5KpU-_c79RoA"

    /** zlib 存储块（level 0） */
    private val encodedStored = "eAEBVACr_3sibmFtZSI6InN0b3JlZC1ibG9ja3MiLCJwcmltYXJ5IjoiMDA3OTZCIiwiYmFja2dyb3VuZCI6IjEwMTAxMCIsInN1cmZhY2UiOiIyMDIwMjAifW3DGQA"

    /** zlib 固定 Huffman */
    private val encodedFixed = "eAGrVspLzE1VslJKy6xITdHNKE1Ly03MU9JRKijKzE0sqlSyUjK3NDVyslDSUUpKTM5OL8ovzUtRslJys3AzdXNW0lEqLi1KS0wGGeEGBko6Svl5wXBBQydDJ0M3pVoA1R0fvQ"

    @Test
    fun `aShellYou 编码方案解出全部角色并保留深浅`() {
        val scheme = ThemeSchemeCodec.parse(encoded).getOrThrow()
        assertEquals("动态方案", scheme.name)
        assertTrue(scheme.isDark)
        assertEquals(9, scheme.colors.size)
        assertEquals(0xFFB69AE0.toInt(), scheme.colors[ThemeRole.Primary.key])
        assertEquals(0xFF17121F.toInt(), scheme.colors[ThemeRole.Background.key])
        assertEquals(0xFF62536F.toInt(), scheme.colors[ThemeRole.OutlineVariant.key])
    }

    @Test
    fun `zlib 存储块与固定 Huffman 都能解开`() {
        assertEquals("stored-blocks", ThemeSchemeCodec.parse(encodedStored).getOrThrow().name)
        assertEquals("fixed-huffman", ThemeSchemeCodec.parse(encodedFixed).getOrThrow().name)
    }

    @Test
    fun `aShellYou 明文也能导入且忽略未知字段`() {
        val scheme = ThemeSchemeCodec.parse(flatJson).getOrThrow()
        assertEquals("平铺方案", scheme.name)
        assertTrue(scheme.isDark)
        assertEquals(4, scheme.colors.size)
        // 六位色值补成不透明
        assertEquals(0xFFF8F5FC.toInt(), scheme.colors[ThemeRole.Background.key])
        assertEquals(0xFFFFFFFF.toInt(), scheme.colors[ThemeRole.Surface.key])
    }

    @Test
    fun `导出再导入颜色不变且带用途说明`() {
        val original = ThemeSchemeCodec.parse(encoded).getOrThrow()
        val exported = ThemeSchemeCodec.export(original)
        assertTrue(exported.contains("\"hints\""))
        assertTrue(exported.contains("页面背景色"))
        assertTrue(exported.contains("#B69AE0"))

        val again = ThemeSchemeCodec.parse(exported).getOrThrow()
        assertEquals(original.name, again.name)
        assertEquals(original.isDark, again.isDark)
        assertEquals(original.colors, again.colors)
        // 每次导入都是新的存档 id
        assertNotEquals(original.id, again.id)
    }

    @Test
    fun `没写深浅时按背景亮度推断`() {
        val dark = ThemeSchemeCodec.parse("""{"primary":"B69AE0","background":"17121F"}""").getOrThrow()
        val light = ThemeSchemeCodec.parse("""{"primary":"7952B8","background":"F8F5FC"}""").getOrThrow()
        assertTrue(dark.isDark)
        assertTrue(!light.isDark)
    }

    @Test
    fun `八位色值保留透明度`() {
        val scheme = ThemeSchemeCodec.parse("""{"colors":{"primary":"#80FFFFFF","background":"#000000"}}""").getOrThrow()
        assertEquals(0x80FFFFFF.toInt(), scheme.colors[ThemeRole.Primary.key])
    }

    @Test
    fun `缺必要颜色或内容认不出时给出中文原因`() {
        val missing = ThemeSchemeCodec.parse("""{"name":"x","background":"000000"}""")
        assertTrue(missing.isFailure)
        assertTrue(missing.exceptionOrNull()?.message?.contains("缺少必要的颜色") == true)

        assertTrue(ThemeSchemeCodec.parse("这不是 JSON").isFailure)
        assertTrue(ThemeSchemeCodec.parse("").isFailure)
        // 截断的 zlib：返回失败而不是崩
        assertTrue(ThemeSchemeCodec.parse(encoded.substring(0, 40)).isFailure)
    }

    @Test
    fun `名字取文件里的否则用文件名且不超过 40 个字符`() {
        val fromFile = ThemeSchemeCodec.parse("""{"primary":"112233","background":"FFFFFF"}""", "我的主题.ashellyoucolorscheme").getOrThrow()
        assertEquals("我的主题", fromFile.name)

        val long = ThemeSchemeCodec.parse("""{"primary":"112233","background":"FFFFFF","name":"${"长".repeat(60)}"}""").getOrThrow()
        assertEquals(40, long.name.length)

        val nameless = ThemeSchemeCodec.parse("""{"primary":"112233","background":"FFFFFF"}""").getOrThrow()
        assertEquals("导入的主题", nameless.name)
    }
}
