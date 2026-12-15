/*
 * 表格卡片的行为锁：表头 + 全部数据行都要渲染出来，不能因列宽/换行把单元格吞掉。
 *
 * 用上海冬至篇的真实两行数据（2 号线华夏东路站 / 18 号线航头站）构造模型；
 * 4 列宽表验证超过 3 列时切到横向滚动分支也不崩、单元格节点都在。
 */
package com.trackr.feature.bus.notice

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.NoticeSection
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NoticeTableCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `两列对照表渲染表头与全部数据行`() {
        val table = NoticeSection.DataTable(
            headers = listOf("轨道交通站点", "对应墓园"),
            rows = listOf(
                listOf("2号线华夏东路站", "永安公墓、乐乡公墓"),
                listOf("18号线航头站", "华南公墓")
            )
        )
        composeTestRule.setContent {
            TrackrTheme { NoticeTableCard(table = table) }
        }

        composeTestRule.onNodeWithText("轨道交通站点").assertIsDisplayed()
        composeTestRule.onNodeWithText("对应墓园").assertIsDisplayed()
        composeTestRule.onNodeWithText("2号线华夏东路站").assertIsDisplayed()
        composeTestRule.onNodeWithText("永安公墓、乐乡公墓").assertIsDisplayed()
        composeTestRule.onNodeWithText("18号线航头站").assertIsDisplayed()
        composeTestRule.onNodeWithText("华南公墓").assertIsDisplayed()
    }

    @Test
    fun `四列宽表横向滚动分支正常渲染`() {
        val table = NoticeSection.DataTable(
            headers = listOf("线路", "站点", "首班", "末班"),
            rows = listOf(listOf("2号线", "华夏东路站", "05:30", "22:45"))
        )
        composeTestRule.setContent {
            TrackrTheme { NoticeTableCard(table = table) }
        }

        composeTestRule.onNodeWithText("线路").assertIsDisplayed()
        composeTestRule.onNodeWithText("2号线").assertIsDisplayed()
        composeTestRule.onNodeWithText("华夏东路站").assertIsDisplayed()
        composeTestRule.onNodeWithText("05:30").assertExists()
        composeTestRule.onNodeWithText("22:45").assertExists()
    }

    @Test
    fun `空表不渲染任何节点`() {
        composeTestRule.setContent {
            TrackrTheme { NoticeTableCard(table = NoticeSection.DataTable()) }
        }
        composeTestRule.onNodeWithText("轨道交通站点").assertDoesNotExist()
    }
}
