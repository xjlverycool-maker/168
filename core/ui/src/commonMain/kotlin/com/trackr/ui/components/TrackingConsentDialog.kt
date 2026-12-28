package com.trackr.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.icon.TrackrIcons

/**
 * 首次开启「行程追踪」时的独立明示告知（与附近站点自动定位的告知互相独立）。
 *
 * 追踪期间平台会持续获取定位并上传坐标用于判定上下车、到站提醒与进度；用户结束追踪后立即停止上传。
 * 同意后才真正启动追踪；拒绝不影响其他功能，下次点击追踪会再次询问。
 */
@Composable
fun TrackingConsentDialog(
    onAgree: () -> Unit,
    onDecline: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDecline,
        icon = {
            Icon(
                imageVector = TrackrIcons.DirectionsBus,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text = "行程追踪与定位说明",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "开始追踪后，追客会在追踪期间持续获取你的位置，用于判断是否上车、计算到站提醒和行程进度。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "· 坐标会发送给当前公交数据源（你导入的本地规则或自建服务），仅用于本次行程的上下车判定与到站计算；\n" +
                        "· 行程追踪与「附近站点自动定位」互相独立，不会改变后者设置；\n" +
                        "· 结束追踪后立即停止定位与坐标上传，不保留行程轨迹。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onAgree) {
                Text("同意并开始追踪", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDecline) {
                Text("暂不追踪", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}
