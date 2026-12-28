package com.trackr.ui.components.transitcode

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.theme.TrackrTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 乘车码悬浮按钮（v4）：由 LazyListState 驱动——滚动中 / 离开顶部时缩成 48×48 图标，回顶部再展开文字 */
@RunWith(RobolectricTestRunner::class)
class TransitCodeFabTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var listState: LazyListState
    private var clicks = 0

    private fun setContent() {
        composeTestRule.setContent {
            TrackrTheme {
                listState = rememberLazyListState()
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().testTag("list")
                    ) {
                        items((1..100).toList()) { Text("第 $it 行", modifier = Modifier.height(48.dp)) }
                    }
                    TransitCodeFab(
                        onClick = { clicks++ },
                        modifier = Modifier.align(Alignment.BottomEnd),
                        listState = listState
                    )
                }
            }
        }
    }

    @Test
    fun startsExpanded_withLabel_andOneTapOpens() {
        setContent()

        // Robolectric 里字宽近似为 0，只断言文字在、按钮可见
        composeTestRule.onNodeWithText("乘车码", useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag(TRANSIT_CODE_FAB_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TRANSIT_CODE_FAB_TAG).performClick()

        assertEquals(1, clicks)
    }

    @Test
    fun scrollAwayFromTop_collapsesTo48dpIcon_backAtTopExpandsAgain() {
        setContent()
        val expandedBounds = composeTestRule.onNodeWithTag(TRANSIT_CODE_FAB_TAG)
            .getUnclippedBoundsInRoot()
        val expandedWidth = expandedBounds.right - expandedBounds.left

        // 手指上推 = 列表离开顶部：文字收起
        composeTestRule.onNodeWithTag("list").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("乘车码", useUnmergedTree = true).assertDoesNotExist()

        // 只剩 48dp × 48dp 图标按钮，读屏仍读「乘车码」，还能点
        val collapsed = composeTestRule.onNodeWithTag(TRANSIT_CODE_FAB_TAG).getUnclippedBoundsInRoot()
        assertEquals(48f, (collapsed.right - collapsed.left).value, 0.5f)
        assertEquals(48f, (collapsed.bottom - collapsed.top).value, 0.5f)
        assertTrue("收起后应比展开态窄", (collapsed.right - collapsed.left) < expandedWidth)
        composeTestRule.onNodeWithContentDescription("乘车码").performClick()
        assertEquals(1, clicks)

        // 回到顶部：重新展开
        composeTestRule.onNodeWithTag("list").performScrollToIndex(0)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("乘车码", useUnmergedTree = true).assertExists()
    }

    @Test
    fun smallOffsetWithinThreshold_keepsLabel() {
        setContent()

        // 偏移 12px 仍算在顶部：不收起
        composeTestRule.runOnIdle { listState.requestScrollToItem(index = 0, scrollOffset = 12) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("乘车码", useUnmergedTree = true).assertExists()
    }

    @Test
    fun offsetBeyondThreshold_collapsesLabel() {
        setContent()

        // 离开顶部超过 20px：收起
        composeTestRule.runOnIdle { listState.requestScrollToItem(index = 0, scrollOffset = 40) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("乘车码", useUnmergedTree = true).assertDoesNotExist()
    }
}
