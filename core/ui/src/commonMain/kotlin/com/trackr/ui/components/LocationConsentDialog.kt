package com.trackr.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.icon.TrackrIcons

/**
 * 首次第三方定位明示告知弹窗（Android / iOS 共用）。
 *
 * 必须在**第一次把任何定位数据发往第三方之前**展示，且不可点击外部关闭：
 * - 「同意并授权」→ 记录用户同意（LocationPrivacyRepository.setConsent），
 *   之后才允许申请系统定位权限并默认进入「自动定位」；
 * - 「仅手动选城，不开启定位」→ 记录拒绝并把定位模式固定为 OFF，不申请系统定位权限；
 *   公交查询、收藏、实时到站、手动选城查天气全部照常可用。
 */
@Composable
fun LocationConsentDialog(
    onAgree: () -> Unit,
    onDecline: () -> Unit,
) {
    AlertDialog(
        // 不允许点外部 / 返回键跳过：必须由用户明确二选一
        onDismissRequest = {},
        icon = {
            Icon(
                imageVector = TrackrIcons.MyLocation,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text = "位置信息使用说明",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "开启定位前，请先了解你的坐标会发给谁、用来做什么。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                ConsentClause(
                    title = "我们会收集什么",
                    body = "开启「自动定位」或点击「使用我的位置」时，读取设备最近一次定位（经纬度、精度、时间），" +
                        "并先做降精度处理再发送：默认收敛到约 110 米网格；可在「我的 → 出行 → 位置精度」改为仅城市中心。",
                )
                ConsentClause(
                    title = "会发给谁、用来做什么",
                    body = "· 公交数据源（你自行导入的本地规则或自建 Trackr 服务）：附近公交站点、站点/线路查询、城市与区县识别——发送模糊化坐标或城市中心坐标。\n" +
                        "· 彩云天气（含 coord2text 区县解析）：天气、生活指数、尾号限行——仅发送城市中心或 3 位小数坐标。\n" +
                        "· 高德地图（如已配置 Key）：坐标转换与逆地理编码——仅发送模糊化坐标。\n" +
                        "以上仅用于上述功能，不做账号画像，不进入广告/埋点系统；本应用不内嵌天气 H5，也不加载任何第三方广告。",
                )
                ConsentClause(
                    title = "你可以怎么选",
                    body = "· 「仅手动选城」：不申请定位权限、不发送任何坐标，公交查询、收藏、实时到站、手动选城查天气全部照常。\n" +
                        "· 「同意并授权」：允许按需定位，可随时在「我的 → 出行 → 位置精度」关闭自动定位、改为仅手动刷新或撤回同意。",
                )
                ConsentClause(
                    title = "随时可撤回",
                    body = "关闭「附近站点自动定位」或选择「已关闭」后，不再采集与外发 GPS 坐标；撤回时会清除已保存的位置数据（仅保留所选城市）。",
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onAgree) {
                Text("同意并授权", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDecline) {
                Text("仅手动选城", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

@Composable
private fun ConsentClause(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
