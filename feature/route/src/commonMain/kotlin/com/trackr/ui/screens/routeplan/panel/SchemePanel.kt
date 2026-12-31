package com.trackr.ui.screens.routeplan.panel

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.action_favorite
import com.trackr.core.designsystem.resources.action_start_tracking
import com.trackr.core.designsystem.resources.ic_play
import com.trackr.core.designsystem.resources.ic_star
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.core.model.AmapTransitSchemeResult
import com.trackr.core.model.CandidateLine
import com.trackr.core.model.GroupTrackingSessionState
import com.trackr.core.model.isValidMetroRgb
import com.trackr.core.model.normalizeMetroLineName
import com.trackr.feature.route.resources.Res as RouteRes
import com.trackr.feature.route.resources.route_leg_n
import com.trackr.feature.route.resources.route_minutes
import com.trackr.feature.route.resources.route_scheme_or
import com.trackr.ui.screens.favoritesgroup.components.legLineColor
import com.trackr.ui.screens.routeplan.SchemeTabUi
import com.trackr.ui.screens.routeplan.departArriveText
import com.trackr.ui.screens.routeplan.planSegments
import com.trackr.ui.screens.routeplan.schemeSummaryText
import com.trackr.ui.screens.routeplan.schemeTransferText
import com.trackr.ui.screens.routeplan.schemeSteps
import com.trackr.ui.screens.routeplan.SchemeStep
import com.trackr.ui.screens.routeplan.SchemeStepKind
import kotlin.time.Clock
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

/**
 * 底部方案面板：最多 3 个方案标签（一直可见，点一下切换）+ 可左右滑动的详情 + 收藏 / 开始追踪。
 * 正在追踪当前方案时，按钮行换成追踪状态条。
 */
@Composable
internal fun SchemePanel(
    tabs: List<SchemeTabUi>,
    pagerState: PagerState,
    trackingSession: GroupTrackingSessionState?,
    onSelectScheme: (Int) -> Unit,
    onLineClick: (CandidateLine) -> Unit,
    onSaveFavorite: () -> Unit,
    onStartTracking: (AmapTransitSchemeResult) -> Unit,
    onConfirmBoarded: () -> Unit,
    onStopTracking: () -> Unit,
    modifier: Modifier = Modifier,
    metroLineColors: Map<String, String> = emptyMap(),
    nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) {
    // 出发时间按拿到方案的那一刻算（和原来一样，方案变了才重算）
    val planNowMillis = remember(tabs) { nowMillis() }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            tabs.forEachIndexed { index, tab ->
                SchemeTab(
                    tab = tab,
                    selected = pagerState.currentPage == index,
                    onClick = { onSelectScheme(index) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("scheme_tab_$index")
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("scheme_pager"),
            verticalAlignment = Alignment.Top,
            pageSpacing = 16.dp
        ) { page ->
            tabs.getOrNull(page)?.let { tab ->
                SchemeDetail(
                    page = page,
                    scheme = tab.scheme,
                    nowMillis = planNowMillis,
                    onLineClick = onLineClick,
                    metroLineColors = metroLineColors
                )
            }
        }

        // 分页点已删：上面那排页签本身就是选中指示器，同一件事不再放两个入口
        Spacer(modifier = Modifier.height(14.dp))

        val current = tabs.getOrNull(pagerState.currentPage)?.scheme
        val isTrackingCurrent = trackingSession != null && !trackingSession.isCompleted &&
            current != null && trackingSession.groupId == current.group.id
        if (isTrackingCurrent) {
            TrackingStatusBar(
                session = trackingSession,
                onConfirmBoarded = onConfirmBoarded,
                onStopTracking = onStopTracking
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onSaveFavorite,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("btn_save_favorite")
                ) {
                    Icon(vectorResource(Res.drawable.ic_star), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(Res.string.action_favorite), fontWeight = FontWeight.Bold)
                }
                // 只追踪这一次，不收藏（规划出来的多半是临时走一趟）
                Button(
                    onClick = { current?.let(onStartTracking) },
                    enabled = current != null,
                    modifier = Modifier
                        .weight(2f)
                        .height(48.dp)
                        .testTag("btn_start_monitor")
                ) {
                    Icon(vectorResource(Res.drawable.ic_play), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(Res.string.action_start_tracking), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** 一个方案标签：名字（最快 / 少换乘 / 少走路）+ 分钟 + 换乘 */
@Composable
private fun SchemeTab(
    tab: SchemeTabUi,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = tab.scheme
    val subColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = tab.label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                maxLines = 2,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("scheme_tab_label")
            )
            Text(
                text = stringResource(RouteRes.string.route_minutes, scheme.durationMinutes),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = schemeTransferText(scheme),
                style = MaterialTheme.typography.labelSmall,
                color = subColor,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SchemeDetail(
    page: Int,
    scheme: AmapTransitSchemeResult,
    nowMillis: Long,
    onLineClick: (CandidateLine) -> Unit,
    metroLineColors: Map<String, String>
) {
    var expanded by remember(page) { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 分钟只在上面那排页签写一次，这里只写页签里没有的「出发 · 到」
        Text(
            text = departArriveText(nowMillis, scheme.durationMinutes),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.testTag("scheme_depart_arrive_$page")
        )

        SegmentBar(segments = remember(scheme) { planSegments(scheme) })

        Text(
            text = schemeSummaryText(scheme),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("scheme_summary_$page")
        )

        scheme.group.legs.forEachIndexed { legIndex, leg ->
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(RouteRes.string.route_leg_n, legIndex + 1),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                leg.candidateLines.forEachIndexed { lineIndex, line ->
                    val isMain = lineIndex == 0
                    val metroRgb = if (line.isMetro) {
                        metroLineColors[normalizeMetroLineName(line.lineName)]
                            ?: line.lineColor.trim().takeIf { isValidMetroRgb(it) }
                    } else null
                    val metroTint = metroRgb?.let { parseSchemeColorRgb(it) }
                    Surface(
                        onClick = { onLineClick(line) },
                        shape = MaterialTheme.shapes.small,
                        color = when {
                            metroTint != null -> metroTint
                            isMain -> legLineColor(legIndex)
                            else -> MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        modifier = Modifier.testTag("scheme_line_chip_${line.lineName}")
                    ) {
                        Text(
                            text = if (isMain) line.lineName else stringResource(RouteRes.string.route_scheme_or, line.lineName),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = when {
                                metroTint != null -> schemeTextOnColor(metroTint)
                                !isMain -> MaterialTheme.colorScheme.onSurfaceVariant
                                // legLineColor 只有 primary / legSecondary(=primary) 两种底色，文字统一用 onPrimary
                                else -> MaterialTheme.colorScheme.onPrimary
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier
                .align(Alignment.Start)
                .heightIn(min = 44.dp)
                .testTag("scheme_expand_$page")
        ) {
            Icon(
                imageVector = TrackrIcons.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(if (expanded) 180f else 0f)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (expanded) "收起详细站点" else "展开具体方案 · 看经过站点",
                style = MaterialTheme.typography.labelLarge
            )
        }

        if (expanded) {
                SchemeSteps(
                    steps = remember(scheme, metroLineColors) { schemeSteps(scheme, metroLineColors) },
                    modifier = Modifier.animateContentSize()
                )
        }
    }
}

/** 展开后的逐段方案：线路信息、步行换乘与经过站点逐站列出 */
@Composable
private fun SchemeSteps(
    steps: List<SchemeStep>,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 300.dp)
            .verticalScroll(rememberScrollState())
            .background(
                MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(8.dp)
            )
            .padding(12.dp)
            .testTag("scheme_steps"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        steps.forEach { step ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (step.kind == SchemeStepKind.RIDE) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when (step.kind) {
                            SchemeStepKind.RIDE -> if (step.isMetro) TrackrIcons.Metro else TrackrIcons.DirectionsBus
                            else -> TrackrIcons.Walk
                        },
                        contentDescription = null,
                        tint = if (step.kind == SchemeStepKind.RIDE) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    step.lineColorRgb.takeIf { it.isNotBlank() }?.let { rgb ->
                        parseSchemeColorRgb(rgb)?.let { color ->
                            Spacer(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(color)
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                        }
                    }
                    Text(
                        text = step.title,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (step.subtitle.isNotEmpty()) {
                        Text(
                            text = step.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (step.stops.size >= 2) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scheme_stop_list_${step.legIndex}")
                        ) {
                            step.stops.forEachIndexed { index, name ->
                                val isTerminal = index == 0 || index == step.stops.lastIndex
                                Row(
                                    modifier = Modifier.height(28.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(if (isTerminal) 9.dp else 6.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isTerminal) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.outlineVariant
                                            )
                                    )
                                    Text(
                                        text = name,
                                        style = if (isTerminal) {
                                            MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold)
                                        } else {
                                            MaterialTheme.typography.bodySmall
                                        },
                                        color = if (isTerminal) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 线路色徽标上的文字按相对亮度选深/浅，保证亮色线路也有足够对比度。 */
private fun schemeTextOnColor(accent: Color): Color {
    val luminance = 0.299 * accent.red + 0.587 * accent.green + 0.114 * accent.blue
    return if (luminance > 0.62f) Color(0xFF1B1B1F) else Color.White
}

/** 算路明文线路色 "R,G,B" → Compose Color；无效值返回 null 由主题色兜底 */
private fun parseSchemeColorRgb(raw: String): Color? {
    val parts = raw.split(",")
    if (parts.size != 3) return null
    val r = parts[0].trim().toIntOrNull() ?: return null
    val g = parts[1].trim().toIntOrNull() ?: return null
    val b = parts[2].trim().toIntOrNull() ?: return null
    if (listOf(r, g, b).any { it !in 0..255 }) return null
    return Color(r, g, b)
}
