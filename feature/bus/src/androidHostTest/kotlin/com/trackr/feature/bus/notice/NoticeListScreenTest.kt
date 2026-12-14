/*
 * 公告列表的行为锁：作者与日期必须和官方 App 一样露出来。
 *
 * 之前这一页只显示「线路 + 日期」，把 author 丢在接口里没用上——而车来了官方
 * 「公告」列表是「车来了 2026年12月01日」。`author` 来自 notice 接口的 `author` 字段
 * （抓包实测固定为「车来了」），不是本地写死的字符串，所以这里用真实报文字段构造。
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

    /** 字段取自 2026-12-14 抓包（[903] response_api.chelaile.net.cn）里的西安首条 */
    private val notice = TransitNotice(
        id = "1797176787601",
        title = "23路等3条线路调整",
        summary = "23路、50路、157路",
        author = "车来了",
        timeText = "2026年12月01日",
        link = "https://www.chelaile.net.cn/nt4web/202612/017f551fd56f4ace891f6eca27484c25.html",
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
        composeTestRule.onNodeWithText("车来了 · 2026年12月01日").assertIsDisplayed()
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
