package com.trackr.ui.components.transitcode

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.ic_qr_code
import com.trackr.ui.animation.LocalAnimationEnabled
import org.jetbrains.compose.resources.vectorResource

/** 列表滚动偏移（px）超过这个值就算离开顶部，收起「乘车码」文字 */
const val TRANSIT_CODE_COLLAPSE_OFFSET_PX = 20

/**
 * 列表正在滚动，或已离开顶部（索引 > 0 / 偏移 > 20px）时收起文字、只留图标。
 * 由 [TransitCodeFab] 用 `derivedStateOf` 观察，只在真假切换时重组，不随每一像素滚动刷新。
 */
fun isTransitCodeLabelCollapsed(listState: LazyListState): Boolean =
    listState.isScrollInProgress ||
        listState.firstVisibleItemIndex > 0 ||
        listState.firstVisibleItemScrollOffset > TRANSIT_CODE_COLLAPSE_OFFSET_PX

/** 测试和 UI 自动化找按钮用 */
const val TRANSIT_CODE_FAB_TAG = "transit_code_fab"

/** 乘车码悬浮按钮高度：红线 1 辅助悬浮控件 44~48dp（这里取 48dp 保证触控） */
val TransitCodeFabHeight = 48.dp

/** 收起态宽度 = 高度 = 48dp：48 × 48 的图标按钮 */
val TransitCodeFabCollapsedWidth = TransitCodeFabHeight

/** 展开态宽度上限（给列表右侧避让留白用）：左右内边距 14×2 + 图标 20 + 间距 8 + 「乘车码」三字约 42 */
val TransitCodeFabExpandedWidth = 100.dp

/**
 * 「乘车码」悬浮按钮（v4：公交页右下角固定一个）。点一下就打开，不藏在长按里。
 *
 * [listState] 接入后：列表滚动中 / 离开顶部时用 `AnimatedVisibility` 平滑收起文字，只剩
 * 48dp × 48dp 图标；回到顶部静止时再展开。读屏始终读「乘车码」。关闭动画（[LocalAnimationEnabled]
 * 为 false）时瞬时切换。打开哪个平台由调用方决定（`TransitCodeLauncher`）。
 *
 * 形状与配色遵循 M3 主操作 FAB 角色：`primaryContainer` / `onPrimaryContainer`、圆角 16dp、
 * 3dp 阴影 + 48dp 高度、20dp 图标。
 */
@Composable
fun TransitCodeFab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState? = null
) {
    val animationsEnabled = LocalAnimationEnabled.current
    val collapsed by remember(listState) {
        derivedStateOf { listState?.let(::isTransitCodeLabelCollapsed) ?: false }
    }
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(TransitCodeFabHeight)
            .testTag(TRANSIT_CODE_FAB_TAG)
            .semantics { contentDescription = TRANSIT_CODE_LABEL },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        tonalElevation = 0.dp,
        shadowElevation = 3.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = vectorResource(Res.drawable.ic_qr_code),
                contentDescription = null,
                modifier = Modifier.width(20.dp).height(20.dp)
            )
            AnimatedVisibility(
                visible = !collapsed,
                enter = if (animationsEnabled) {
                    expandHorizontally(tween(200, easing = FastOutSlowInEasing)) +
                        fadeIn(tween(200, easing = FastOutSlowInEasing))
                } else {
                    EnterTransition.None
                },
                exit = if (animationsEnabled) {
                    shrinkHorizontally(tween(140, easing = FastOutSlowInEasing)) +
                        fadeOut(tween(120, easing = FastOutSlowInEasing))
                } else {
                    ExitTransition.None
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = TRANSIT_CODE_LABEL,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private const val TRANSIT_CODE_LABEL = "乘车码"
