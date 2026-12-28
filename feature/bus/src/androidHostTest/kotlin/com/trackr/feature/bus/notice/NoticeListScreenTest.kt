/*
 * 公告列表的行为锁：作者与日期必须和官方 App 一样露出来。
 *
 * 之前这一页只显示「线路 + 日期」，把 author 丢在接口里没用上——公告列表的发布者行
 * 形如「发布者 2026年12月01日」。`author` 来自公告接口的 `author` 字段，
 * 不是本地写死的字符串，所以这里用报文字段构造。
 */
package com.trackr.feature.bus.notice

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.TransitNotice
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NoticeListScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    /** 字段结构取自公告列表响应里的西安首条 */
    private val notice = TransitNotice(
        id = "1797176787601",
        title = "23路等3条线路调整",
        summary = "23路、50路、157路",
        author = "公交集团",
        timeText = "2026年12月01日",
        link = "https://notice.example.org/news/017f551f.html",
        publishedAtMillis = 1797176620000
    )

    @Test
    fun `列表卡片显示作者与日期`() {
        composeTestRule.setContent {
            TrackrTheme {
                NoticeListScreen(
                    cityName = "西安",
                    notices = listOf(notice),
                    onBack = {},
                    onOpenNotice = {}
                )
            }
        }

        composeTestRule.onNodeWithText("23路等3条线路调整").assertIsDisplayed()
        composeTestRule.onNodeWithText("23路、50路、157路").assertIsDisplayed()
        // 作者与日期同一行，用「 · 」连接；缺 author 的旧实现只会剩「2026年12月01日」
        composeTestRule.onNodeWithText("公交集团 · 2026年12月01日").assertIsDisplayed()
    }

    @Test
    fun `点击卡片回传对应公告`() {
        var opened: TransitNotice? = null
        composeTestRule.setContent {
            TrackrTheme {
                NoticeListScreen(
                    cityName = "西安",
                    notices = listOf(notice),
                    onBack = {},
                    onOpenNotice = { opened = it }
                )
            }
        }

        composeTestRule.onNodeWithText("23路等3条线路调整").performClick()
        assertEquals(notice.id, opened?.id)
        assertEquals(notice.link, opened?.link)
    }
}
