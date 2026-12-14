package com.trackr.feature.bus.notice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.resources.Res as DsRes
import com.trackr.core.designsystem.resources.ic_back
import com.trackr.core.designsystem.resources.ic_bell
import com.trackr.core.designsystem.resources.ic_chevron_right
import com.trackr.core.model.TransitNotice
import com.trackr.feature.bus.resources.Res as BusRes
import com.trackr.feature.bus.resources.bus_notice_list_empty
import com.trackr.feature.bus.resources.bus_notice_list_empty_hint
import com.trackr.feature.bus.resources.bus_notice_list_title
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

/**
 * 公告列表页（顶栏「公告」进来）。
 *
 * 与首页那条公告横幅并存：横幅只露最新一条（一眼看到、点开是弹层），
 * 列表页是把同城全部公告按时间铺开。数据直接复用首页那个 Activity 级 ViewModel
 * 已经拉好的 `notices`，所以进列表不会重新发请求，也不会出现「列表和横幅不一致」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoticeListScreen(
    cityName: String,
    notices: List<TransitNotice>,
    onBack: () -> Unit,
    onOpenNotice: (TransitNotice) -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(BusRes.string.bus_notice_list_title),
                            style = MaterialTheme.typography.titleLarge
                        )
                        if (cityName.isNotBlank()) {
                            Text(
                                text = cityName,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = vectorResource(DsRes.drawable.ic_back),
                            contentDescription = "返回"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { innerPadding ->
        if (notices.isEmpty()) {
            EmptyNotices(modifier = Modifier.fillMaxSize().padding(innerPadding))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(notices, key = { it.id }) { notice ->
                    NoticeRow(notice = notice, onClick = { onOpenNotice(notice) })
                }
            }
        }
    }
}

@Composable
private fun NoticeRow(notice: TransitNotice, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        // M3 Expressive：大圆角容器 + 低层级表面色，比描边卡片更贴近公告「阅读」的气质
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = notice.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (notice.summary.isNotBlank()) {
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = notice.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // 作者与日期同一行：官方列表（「公告」页）就是「车来了 2026年12月01日」，
                // author 来自 notice 接口的 `author` 字段（实测固定为「车来了」），不是本地写死
                val metaLine = listOf(notice.author, notice.timeText)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                if (metaLine.isNotBlank()) {
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = vectorResource(DsRes.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EmptyNotices(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 32.dp)
        ) {
            // 用色块圆环做「空」的视觉锚点，避免只有一个居中的灰字
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Icon(
                    imageVector = vectorResource(DsRes.drawable.ic_bell),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(18.dp).size(28.dp)
                )
            }
            Text(
                text = stringResource(BusRes.string.bus_notice_list_empty),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = stringResource(BusRes.string.bus_notice_list_empty_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
