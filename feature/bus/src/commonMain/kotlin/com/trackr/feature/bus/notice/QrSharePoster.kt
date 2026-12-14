/*
 * 公告二维码海报。
 *
 * 官方 jsApiList 里 `scanQRCode` 是被注释掉的——网页端只能扫码，不能生成码。
 * App 里把方向反过来更有用：生成这张公告的二维码，别人扫一下就能在自己手机上打开。
 *
 * 二维码本身用 qrcode-kotlin（纯 Kotlin 多平台）在后台线程直接渲成 PNG 字节，
 * 不在 UI 线程算矩阵、也不自己画定位图案；海报整块用 GraphicsLayer 截图导出，
 * 这样导出的图片和用户看到的一模一样（含作者、日期、来源），不需要两套排版代码。
 */
package com.trackr.feature.bus.notice

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.trackr.core.model.NoticeArticle
import com.trackr.feature.bus.resources.Res as BusRes
import com.trackr.feature.bus.resources.bus_notice_qr_close
import com.trackr.feature.bus.resources.bus_notice_qr_failed
import com.trackr.feature.bus.resources.bus_notice_qr_hint
import com.trackr.feature.bus.resources.bus_notice_qr_send
import com.trackr.feature.bus.resources.bus_notice_qr_title
import com.trackr.feature.bus.resources.ic_chelaile_logo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import qrcode.QRCode
import qrcode.raw.ErrorCorrectionLevel

/**
 * 二维码海报弹窗。
 *
 * @param onShareImage 导出成功后的 PNG 字节，调用方交给 [PlatformShareHandler.shareImage]
 */
@Composable
fun QrSharePosterDialog(
    article: NoticeArticle,
    onDismiss: () -> Unit,
    onShareImage: (ByteArray) -> Unit
) {
    val graphicsLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    // 生成二维码 = 编码 + PNG 压缩，属于 CPU 活，放到 Default 上，别卡住弹窗动画
    val qrBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = article.url) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                QRCode.ofSquares()
                    .withSize(8)
                    // 中心要盖官方图标：容错提到 H（30%）。这条不是「H 级万能」的借口，
                    // 只是给「中心必然缺块」留出预算；真正能盖多大，见下方 18dp 的实测记录。
                    .withErrorCorrectionLevel(ErrorCorrectionLevel.VERY_HIGH)
                    .build(article.url)
                    // 4.x 的 render() 返回 QRCodeGraphics；要 PNG 字节走 renderToBytes()
                    .renderToBytes()
                    .decodeToImageBitmap()
            }.getOrNull()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        /*
         * 整个弹窗必须有一层不透明容器。
         *
         * 之前只有海报卡片自己是 Surface，底部「关闭 / 分享海报图片」按钮直接放在 Dialog 的透明根上，
         * 真机上看就是两个按钮浮在公告正文和线路图上。这里给 Column 补背景与内边距：
         * 按钮有归属，海报卡片仍是唯一的截图区（GraphicsLayer 只录海报那层 Surface）。
         */
        Column(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(28.dp)
                )
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // ---- 可截图区域：所见即所得 ----
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier
                    .fillMaxWidth()
                    .drawWithContent {
                        graphicsLayer.record { this@drawWithContent.drawContent() }
                        drawLayer(graphicsLayer)
                    }
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = listOf(article.author, article.publishDate)
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }

                    Text(
                        text = article.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (article.shareDescription.isNotBlank()) {
                        Text(
                            text = article.shareDescription,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(BusRes.string.bus_notice_qr_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(BusRes.string.bus_notice_qr_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (article.source.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = article.source,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White,
                            tonalElevation = 2.dp
                        ) {
                            val bitmap = qrBitmap
                            if (bitmap == null) {
                                Box(
                                    modifier = Modifier.size(96.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp))
                                }
                            } else {
                                /*
                                 * 中心盖官方图标。
                                 *
                                 * 白底圆角衬垫是必须的：qrcode-kotlin 不提供「跳过中心模块」的钩子，
                                 * 直接叠图会让下面的黑点从图标透明处透出来，既难看也影响识别。
                                 *
                                 * 18dp 是实测值（2026-12-14 真机导出图复测）。真实链路上这块码只有
                                 * 240px（80dp @3x），符号约 57 模块、单模块 ≈4px；白底 54px 占边长
                                 * 22.5%、面积 5.1%。用 zxing-cpp（与手机端 ZXing / ML Kit 同族算法）
                                 * 在「洁净 / 翻拍（模糊 + JPEG 80）/ 低清再放大」三档画质下扫：
                                 * 遮盖边长到 48% 仍解出原链接，50%（面积 25%）才失败。
                                 * 22.5% 留出一倍以上余量，想放大到 30% 也不会掉出安全区。
                                 *
                                 * 这里必须记一笔反面案例，免得后人再被同一把歪尺子误导：
                                 * 早前用 OpenCV `detectAndDecode` 直接读 240px 原图，连「没盖图标」的
                                 * 原码都解不出来（4px/模块它要先放大），于是把「解码器分辨率不足」写成了
                                 * 「遮盖 25% 就失败」。量阈值之前先确认：解码器能在原尺寸解出未修改的码。
                                 *
                                 * 图标用打包进 composeResources 的官方 PNG，不联网：海报导出时不会出现
                                 * 「点了分享，中心还空一块」的竞态；`3IRCbjgq.png` 是 140×140 RGBA，
                                 * 18dp 在 xxhdpi 下 54px（图标本体 48px），尺寸足够。
                                 */
                                Box(
                                    modifier = Modifier
                                        .size(96.dp)
                                        .padding(8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = bitmap,
                                        contentDescription = stringResource(BusRes.string.bus_notice_qr_title),
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color.White,
                                        modifier = Modifier.size(18.dp),
                                        shadowElevation = 1.dp
                                    ) {
                                        Image(
                                            painter = painterResource(BusRes.drawable.ic_chelaile_logo),
                                            contentDescription = "车来了",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize().padding(1.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = article.url,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Start
                    )
                }
            }

            if (failed) {
                Text(
                    text = stringResource(BusRes.string.bus_notice_qr_failed),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // ---- 操作区（不进截图） ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = CircleShape
                ) {
                    Text(stringResource(BusRes.string.bus_notice_qr_close))
                }
                Button(
                    onClick = {
                        if (exporting) return@Button
                        exporting = true
                        failed = false
                        scope.launch {
                            val bytes = runCatching {
                                graphicsLayer.toImageBitmap().encodeToPngBytes()
                            }.getOrNull()
                            exporting = false
                            if (bytes == null || bytes.isEmpty()) {
                                failed = true
                            } else {
                                onShareImage(bytes)
                            }
                        }
                    },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = CircleShape,
                    enabled = !exporting
                ) {
                    if (exporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(stringResource(BusRes.string.bus_notice_qr_send))
                }
            }
        }
    }
}

/**
 * Compose `ImageBitmap` → PNG 字节。
 *
 * 必须走平台实现：Android 上 `ImageBitmap` 背后是 `android.graphics.Bitmap`（用 compress），
 * iOS 上是 Skia 的 `Bitmap`（用 Skia 的 PNG 编码）。commonMain 没有统一的编码 API。
 */
expect fun ImageBitmap.encodeToPngBytes(): ByteArray?
