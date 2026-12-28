package com.trackr.ui.screens.me

import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.CustomSourceConfig
import com.trackr.core.model.CustomSourceMode
import com.trackr.core.model.SavedRule
import com.trackr.core.testing.FakeAmapKeyRepository
import com.trackr.core.testing.FakeSettingsRepository
import com.trackr.data.repository.FakeScheduledReminderRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 「我的 → 数据来源」：标准列表导航行 + 底部弹窗。
 * 行内只展示当前数据源名称（单行截断），不再把多份规则的胶囊硬塞进同一行；
 * 点整行弹出单选列表（每份规则独占一行），底部按钮进入数据源管理页。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MeDataSourceSwitchTest {

    @get:Rule
    val rule = createComposeRule()

    private fun savedRule(name: String, digest: String, schemaVersion: Int = 1, hosts: String = "api.example.org") = SavedRule(
        ruleJson = """{"schemaVersion":$schemaVersion}""",
        ruleName = name,
        ruleDigest = digest,
        approvedHostsCsv = hosts
    )

    private fun sourceConfig(rules: List<SavedRule> = listOf(savedRule("规则甲", "rule-a"), savedRule("规则乙", "rule-b"))): CustomSourceConfig {
        val first = rules.first()
        return CustomSourceConfig(
            mode = CustomSourceMode.LOCAL_RULE,
            ruleJson = first.ruleJson,
            ruleName = first.ruleName,
            ruleDigest = first.ruleDigest,
            approvedHostsCsv = first.approvedHostsCsv,
            privacyConfirmed = true,
            savedRules = rules
        )
    }

    /** 截图里的真实挤压场景：5 条规则、名称长短不一，主题是第二份长名称。 */
    private fun fiveRuleConfig(): CustomSourceConfig {
        val rules = listOf(
            savedRule("车来了v2", "rule-1", schemaVersion = 2, hosts = "web.chelaile.net.cn"),
            savedRule("掌上公交（全功能扩展 v2）", "rule-2", schemaVersion = 2, hosts = "h5.mygolbs.com"),
            savedRule("掌上公交（全国通用 v1）", "rule-3", schemaVersion = 1, hosts = "h5.mygolbs.com"),
            savedRule("车来了", "rule-4", schemaVersion = 1, hosts = "web.chelaile.net.cn"),
            savedRule("掌上公交", "rule-5", schemaVersion = 1, hosts = "h5.mygolbs.com")
        )
        return sourceConfig(rules).let { config ->
            val active = rules[1]
            config.copy(
                ruleJson = active.ruleJson,
                ruleName = active.ruleName,
                ruleDigest = active.ruleDigest,
                approvedHostsCsv = active.approvedHostsCsv
            )
        }
    }

    private fun openSheet() {
        rule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("row_data_source"))
        rule.onNodeWithTag("row_data_source").performClick()
        rule.waitForIdle()
    }

    @Test
    fun tappingDataSourceRow_opensSheetAndSwitchesRule() {
        val settings = FakeSettingsRepository().apply { setCustomSource(sourceConfig()) }
        val notices = MeNotices()
        val viewModel = MeViewModel(
            settings = settings,
            reminderRepository = FakeScheduledReminderRepository(),
            amapKeys = FakeAmapKeyRepository(),
            notices = notices,
            switcher = DataSourceSwitcher(settings, notices)
        )
        rule.setContent {
            TrackrTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                MeScreen(state = state, onEvent = viewModel::onEvent)
            }
        }
        rule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("row_data_source"))
        // 行内只显示当前使用的规则名
        rule.onNodeWithText("规则甲", useUnmergedTree = true).assertExists()

        rule.onNodeWithTag("row_data_source").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("data_source_sheet_rule-a").assertIsSelected()
        rule.onNodeWithTag("data_source_sheet_rule-b").assertIsNotSelected()

        // 弹窗里点第二份规则：仓库、ViewModel 状态、行内名称一起换过去，弹窗收起
        rule.onNodeWithTag("data_source_sheet_rule-b").performClick()
        rule.waitForIdle()
        assertEquals("rule-b", settings.customSource.value.ruleDigest)
        rule.onNodeWithTag("data_source_sheet_rule-b").assertDoesNotExist()
        rule.onNodeWithText("规则乙", useUnmergedTree = true).assertExists()
    }

    @Test
    fun dataSourceRow_withFiveRules_doesNotSqueezeTitleOrValue() {
        rule.setContent {
            TrackrTheme {
                MeScreen(
                    state = MeUiState(customSource = fiveRuleConfig()),
                    onEvent = {}
                )
            }
        }
        rule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("row_data_source"))
        val root = rule.onRoot().getUnclippedBoundsInRoot()
        val row = rule.onNodeWithTag("row_data_source").getUnclippedBoundsInRoot()
        assertTrue(
            "数据来源行不应超出屏幕（row=${row.right}, root=${root.right}）",
            row.right <= root.right && row.left >= root.left
        )

        // 标题必须保持单行横向排布：被挤成竖排时高约 4 行字高
        val title = rule.onNodeWithText("数据来源", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val titleWidth = title.right - title.left
        val titleHeight = title.bottom - title.top
        assertTrue(
            "「数据来源」标题应单行显示（宽=$titleWidth, 高=$titleHeight）",
            titleHeight <= 32.dp && titleWidth > titleHeight * 2
        )

        // 右侧当前数据源名称仍在行内，且单行截断不挤出屏幕
        val value = rule.onNodeWithText("掌上公交（全功能扩展 v2）", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(
            "当前数据源名称应单行截断在行内（value=${value.right}, root=${root.right}）",
            value.right <= root.right && value.right - value.left <= 180.dp
        )
        // 其他规则不再平铺在行内
        rule.onNodeWithText("车来了v2").assertDoesNotExist()
        rule.onNodeWithText("掌上公交").assertDoesNotExist()
    }

    @Test
    fun dataSourceSheet_withFiveRules_listsEachRuleFullyWithBadges() {
        rule.setContent {
            TrackrTheme {
                MeScreen(
                    state = MeUiState(customSource = fiveRuleConfig()),
                    onEvent = {}
                )
            }
        }
        openSheet()

        // 弹窗是独立窗口：以 w360dp 屏宽为界，验证每个选项都完整落在屏幕内
        listOf("rule-1", "rule-2", "rule-3", "rule-4", "rule-5").forEach { digest ->
            val row = rule.onNodeWithTag("data_source_sheet_$digest")
            row.assertIsDisplayed()
            val bounds = row.getUnclippedBoundsInRoot()
            assertTrue(
                "弹窗选项 $digest 应完整显示在屏幕内（left=${bounds.left}, right=${bounds.right}）",
                bounds.left >= 0.dp && bounds.right <= 360.dp
            )
        }
        rule.onNodeWithTag("data_source_sheet_rule-2").assertIsSelected()
        rule.onAllNodesWithText("v2").assertCountEquals(2)
        rule.onAllNodesWithText("v1").assertCountEquals(3)
        rule.onAllNodesWithText("使用中").assertCountEquals(1)
        // 行内当前名称与弹窗选项各出现一次
        rule.onAllNodesWithText("掌上公交（全功能扩展 v2）").assertCountEquals(2)
        rule.onNodeWithText("管理数据来源").assertIsDisplayed()
    }

    @Test
    fun dataSourceSheet_manageButton_opensManagement() {
        val events = mutableListOf<MeEvent>()
        rule.setContent {
            TrackrTheme {
                MeScreen(
                    state = MeUiState(customSource = fiveRuleConfig()),
                    onEvent = { events += it }
                )
            }
        }
        openSheet()
        rule.onNodeWithTag("data_source_sheet_manage").performClick()
        rule.waitForIdle()
        assertEquals(listOf<MeEvent>(MeEvent.OpenDataSource), events)
    }

    @Test
    fun tappingDataSourceSheetRule_requestsOnlyThatRule() {
        val events = mutableListOf<MeEvent>()
        rule.setContent {
            TrackrTheme {
                MeScreen(
                    state = MeUiState(customSource = sourceConfig()),
                    onEvent = { events += it }
                )
            }
        }
        openSheet()
        rule.onNodeWithTag("data_source_sheet_rule-b").performClick()
        assertEquals(listOf<MeEvent>(MeEvent.UseDataSourceRule("rule-b")), events)
    }

    @Test
    fun tappingDataSourceRow_withoutRules_opensManagementDirectly() {
        val events = mutableListOf<MeEvent>()
        rule.setContent {
            TrackrTheme {
                MeScreen(
                    state = MeUiState(customSource = CustomSourceConfig()),
                    onEvent = { events += it }
                )
            }
        }
        rule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("row_data_source"))
        rule.onNodeWithText("未接入").assertExists()
        rule.onNodeWithTag("row_data_source").performClick()
        rule.waitForIdle()
        assertEquals(listOf<MeEvent>(MeEvent.OpenDataSource), events)
        rule.onNodeWithTag("data_source_sheet_rule-a").assertDoesNotExist()
    }
}
