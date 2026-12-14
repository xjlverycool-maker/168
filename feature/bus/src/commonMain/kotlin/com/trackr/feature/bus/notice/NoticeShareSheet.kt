/*
 * 公告分享底栏（M3 ModalBottomSheet）。
 *
 * 还原车来了官方 App 的分享弹窗结构：第一排四个社交渠道、第二排「二维码 / 更多」、底部整条「取消」。
 * 官方是通过 `cll.onShareMenuPoped()` 交给原生层弹的（见 cllforshare.js），不是 H5 弹层。
 *
 * 图标用「品牌色圆底 + 单字」而不是第三方 logo：
 * 微信 / QQ 的图标是注册商标，自己画一个走样的版本比用文字更糟；单字在 52dp 圆底上
 * 辨识度足够，也不会在深浅主题下失真。品牌色只在这一处集中定义，不散落到页面里。
 */
package com.trackr.feature.bus.notice

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trackr.feature.bus.resources.Res as BusRes
import com.trackr.feature.bus.resources.bus_notice_share_cancel
import com.trackr.feature.bus.resources.bus_notice_share_moments
import com.trackr.feature.bus.resources.bus_notice_share_qq
import com.trackr.feature.bus.resources.bus_notice_share_qr
import com.trackr.feature.bus.resources.bus_notice_share_qzone
import com.trackr.feature.bus.resources.bus_notice_share_system
import com.trackr.feature.bus.resources.bus_notice_share_title
import com.trackr.feature.bus.resources.bus_notice_share_wechat
import org.jetbrains.compose.resources.stringResource

/**
 * 渠道品牌色。
 *
 * 只用于「圆底」，文字色单独给：QQ 空间的亮黄配白字对比度不足（约 1.6:1），
 * 必须用近黑字，否则在户外强光下看不清。
 */
private object ShareBrand {
    val WeChat = Color(0xFF07C160)
    val QQ = Color(0xFF12B7F5)
    val QZone = Color(0xFFFFCE00)
    val QZoneText = Color(0xFF1B1B1B)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoticeShareSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onSelect: (NoticeShareChannel) -> Unit
) {
    if (!visible) return

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = stringResource(BusRes.string.bus_notice_share_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                maxItemsInEachRow = 4,
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ShareEntry(
                    glyph = "朋",
                    label = stringResource(BusRes.string.bus_notice_share_moments),
                    brand = ShareBrand.WeChat
                ) { onSelect(NoticeShareChannel.WECHAT_MOMENTS) }

                ShareEntry(
                    glyph = "微",
                    label = stringResource(BusRes.string.bus_notice_share_wechat),
                    brand = ShareBrand.WeChat
                ) { onSelect(NoticeShareChannel.WECHAT_FRIEND) }

                ShareEntry(
                    glyph = "Q",
                    label = stringResource(BusRes.string.bus_notice_share_qq),
                    brand = ShareBrand.QQ
                ) { onSelect(NoticeShareChannel.QQ) }

                ShareEntry(
                    glyph = "空",
                    label = stringResource(BusRes.string.bus_notice_share_qzone),
                    brand = ShareBrand.QZone,
                    glyphColor = ShareBrand.QZoneText
                ) { onSelect(NoticeShareChannel.QZONE) }

                ShareEntry(
                    glyph = "码",
                    label = stringResource(BusRes.string.bus_notice_share_qr),
                    brand = MaterialTheme.colorScheme.primary
                ) { onSelect(NoticeShareChannel.QR_CODE) }

                ShareEntry(
                    glyph = "更",
                    label = stringResource(BusRes.string.bus_notice_share_system),
                    brand = MaterialTheme.colorScheme.tertiary
                ) { onSelect(NoticeShareChannel.SYSTEM) }
            }

            FilledTonalButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = CircleShape
            ) {
                Text(
                    text = stringResource(BusRes.string.bus_notice_share_cancel),
                    style = MaterialTheme.typography.titleSmall
                )
            }
        }
    }
}

@Composable
private fun ShareEntry(
    glyph: String,
    label: String,
    brand: Color,
    glyphColor: Color = Color.White,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(74.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(shape = CircleShape, color = brand, modifier = Modifier.size(52.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = glyph,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = glyphColor
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
