/*
 * 首页「城市公告」底部弹层的显示与滚动行为锁。
 *
 * 背景：NoticeSheet 之前把 fillMaxHeight(0.85f) 传在 ModalBottomSheet 的 modifier 上，
 * 该 modifier 作用在顶部对齐的弹窗容器，导致弹层只占屏幕上方 85%，底部露出首页的
 * TabBar / 乘车码 / 线路。修复后高度改加在弹层内容 Column，列表 weight(1f) 独立滚动。
 * 这里锁住组合行为：弹层标题与首条可见、列表能滚到最后一条、点击公告项回调链接。
 */
package com.trackr.feature.bus.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitNotice
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NoticeSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val notices = (1..8).map { i ->
        TransitNotice(
            id = "n$i",
            title = "公告标题 $i",
            summary = "公告摘要 $i",
            author = "车来了",
            timeText = "2026年12月0${i}日",
            link = "https://www.chelaile.net.cn/nt4web/202612/$i.html"
        )
    }

    private fun setSheetContent(uriHandler: UriHandler = object : UriHandler {
        override fun openUri(uri: String) = Unit
    }) {
        composeTestRule.setContent {
            TrackrTheme {
                CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                    BusHomeScreen(
                        state = BusHomeUiState(
                            currentCity = TransitCity(cityId = "051", cityName = "惠州", province = "广东"),
                            notices = notices,
                            isNoticeSheetOpen = true
                        ),
                        onEvent = {}
                    )
                }
            }
        }
    }

    @Test
    fun `公告弹层显示标题且列表可独立滚动到最后一条`() {
        setSheetContent()

        composeTestRule.onNodeWithText("城市公告").assertIsDisplayed()
        composeTestRule.onNodeWithTag(BusHomeTags.noticeRow("n1")).assertIsDisplayed()

        composeTestRule
            .onNodeWithTag(BusHomeTags.NOTICE_SHEET)
            .performScrollToNode(hasTestTag(BusHomeTags.noticeRow("n8")))
        composeTestRule.onNodeWithTag(BusHomeTags.noticeRow("n8")).assertIsDisplayed()
    }

    @Test
    fun `点击公告项打开对应原文链接`() {
        val opened = mutableListOf<String>()
        setSheetContent(object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        })

        composeTestRule
            .onNodeWithTag(BusHomeTags.noticeRow("n1"))
            .performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(listOf(notices.first().link), opened)
    }
}
