/*
 * 公告二维码海报。
 *
 * 官方 jsApiList 里 `scanQRCode` 是被注释掉的——网页端只能扫码，不能生成码。
 * App 里把方向反过来更有用：生成这张公告的二维码，别人扫一下就能在自己手机上打开。
 *
 * 二维码本身用 qrcode-kotlin（纯 Kotlin 多平台）在后台线程直接渲成 PNG 字节，
 * 不在 UI 线程算矩阵、也不自己画定位图案；海报整块用 GraphicsLayer 截图导出，
 * 这样导出的图片和用户看到的一模一样（含作者、日期、来源），不需要两套排版代码。
 *
 * 版式分三层，各自有明确边界：
 * 1. **可截图的海报卡片**：渐变顶栏（作者 / 日期）+ 大字号标题 + 线路摘要 + 域名脚注 + 二维码；
 * 2. **不进入截图的「复制完整原文链接」胶囊**：海报是图片、链接点不了，复制入口只能放在截图区外；
 * 3. **不进入截图的「关闭 / 分享海报图片」按钮**。
 *
 * 海报里**不再出现完整 URL**：那串 `nt4web/202612/<32 位 hash>.html` 既点不了、单行又放不下，
 * 之前被 `TextOverflow.Ellipsis` 切成「…017f…」一串省略号，是版式里最扎眼的一处破绽。
 * 现在只展示干净域名（`www.chelaile.net.cn`），完整链接交给二维码与复制胶囊。
 */
package com.trackr.feature.bus.notice

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.trackr.core.designsystem.resources.Res as DsRes
import com.trackr.core.designsystem.resources.ic_bus
import com.trackr.core.designsystem.resources.ic_check
import com.trackr.core.designsystem.resources.ic_copy
import com.trackr.core.model.NoticeArticle
import com.trackr.core.model.NoticeSection
import com.trackr.feature.bus.resources.Res as BusRes
import com.trackr.feature.bus.resources.bus_notice_qr_close
import com.trackr.feature.bus.resources.bus_notice_qr_copied
import com.trackr.feature.bus.resources.bus_notice_qr_copy_link
import com.trackr.feature.bus.resources.bus_notice_qr_failed
import com.trackr.feature.bus.resources.bus_notice_qr_send
import com.trackr.feature.bus.resources.bus_notice_qr_title
import com.trackr.feature.bus.resources.ic_chelaile_logo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource
import qrcode.QRCode
import qrcode.raw.ErrorCorrectionLevel

/** 复制成功反馈停留时长：够看清，又不至于一直挂着「已复制」 */
private const val COPIED_FEEDBACK_MILLIS = 1_800L

/**
 * 二维码海报弹窗。
 *
 * @param onDismiss 关闭弹窗
 * @param onCopyLink 把完整原文链接写入系统剪贴板（由平台的 [PlatformShareHandler.copyText] 承担，
 *   本组件不直接碰平台剪贴板 API；复制反馈状态仍留在弹窗内）
 * @param onShareImage 导出成功后的 PNG 字节，调用方交给 [PlatformShareHandler.shareImage]
 */
@Composable
fun QrSharePosterDialog(
    article: NoticeArticle,
    onDismiss: () -> Unit,
    onCopyLink: (String) -> Unit,
    onShareImage: (ByteArray) -> Unit
) {
    val graphicsLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    // 复制反馈 1.8 秒后自动复位；重复点击会重置计时（key 变化重启 effect）
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_FEEDBACK_MILLIS)
            copied = false
        }
    }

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

    // 海报脚注与复制胶囊只显示干净域名；空 URL 时留空，不让 "://" 之类残片露出来
    val cleanDomain = remember(article.url) {
        article.url.substringAfter("://", "").substringBefore("/").substringBefore("?").trim()
    }
    // 副标题摘要：优先编号小标题（调整23路 · 调整50路 · 调整157路），退回涉及线路，再退首段
    val routeSummary = remember(article) { noticeRouteSummary(article) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        /*
         * 整个弹窗必须有一层不透明容器。
         *
         * 之前只有海报卡片自己是 Surface，底部按钮直接放在 Dialog 的透明根上，
         * 真机上看就是控件浮在公告正文和线路图上。现在统一收在 surfaceContainerLow 的
         * Surface 里：海报卡片仍是唯一的截图区（GraphicsLayer 只录海报那层 Surface）。
         */
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // ================= 1. 可截图区域：所见即所得 =================
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(
                        width = 1.5.dp,
                        brush = Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
                            )
                        )
                    ),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawWithContent {
                            graphicsLayer.record { this@drawWithContent.drawContent() }
                            drawLayer(graphicsLayer)
                        }
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        /*
                         * 顶部品牌色块横幅：朋友圈缩略图只有指甲盖大，白底细字在九宫格里
                         * 会糊成一片；高饱和的 primaryContainer → secondaryContainer 渐变
                         * 加把作者、日期抬成同一行的粗体徽章，缩小后第一眼仍能认出「车来了」。
                         */
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primaryContainer,
                                            MaterialTheme.colorScheme.secondaryContainer
                                        )
                                    )
                                )
                                .padding(horizontal = 20.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = vectorResource(DsRes.drawable.ic_bus),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = article.author.ifBlank { "公交出行公告" },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }

                            if (article.publishDate.isNotBlank()) {
                                Text(
                                    text = article.publishDate,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                        .copy(alpha = 0.85f)
                                )
                            }
                        }

                        // 中部核心内容区：大字号标题 + 线路摘要 + 脚注与二维码
                        Column(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = article.title,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 32.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (routeSummary.isNotBlank()) {
                                Text(
                                    text = routeSummary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant
                                    .copy(alpha = 0.5f)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = stringResource(BusRes.string.bus_notice_qr_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (article.source.isNotBlank()) {
                                        Text(
                                            text = article.source,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    /*
                                     * 脚注只放干净域名，替代原来那行被省略号切碎的长 URL。
                                     * 海报是图片：完整链接既点不了、也念不出来，想复制的人
                                     * 用弹窗里的复制胶囊，想打开的人扫右边二维码。
                                     */
                                    if (cleanDomain.isNotBlank()) {
                                        Text(
                                            text = cleanDomain,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }

                                /*
                                 * 白底 + 细描边托盘：在 surfaceContainerLowest 的卡片上，
                                 * 纯白二维码托盘原本没有边界，加一圈 outlineVariant 描边
                                 * 才看得出「码是嵌在卡片里的一个独立元素」。
                                 */
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.White,
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = MaterialTheme.colorScheme.outlineVariant
                                            .copy(alpha = 0.4f)
                                    )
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
                        }
                    }
                }

                // ================= 2. 复制胶囊（不进截图区） =================
                /*
                 * 交互提示不能进海报：分享出去的图片里出现一个「点了没反应」的复制按钮，
                 * 比没有更糟。胶囊整行可点，点击把完整 article.url 写入剪贴板并切到
                 * 「已复制完整链接」+ 对勾 1.8 秒，再自动复位。
                 *
                 * 用 M3 语义色（primary / onSurfaceVariant），不写死微信绿这类品牌色值：
                 * 复制成功不是「微信渠道」语义，跟着主题走才和暗色模式一致。
                 */
                Surface(
                    onClick = {
                        onCopyLink(article.url)
                        copied = true
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = vectorResource(
                                if (copied) DsRes.drawable.ic_check else DsRes.drawable.ic_copy
                            ),
                            contentDescription = null,
                            tint = if (copied) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (copied) {
                                stringResource(BusRes.string.bus_notice_qr_copied)
                            } else {
                                cleanDomain.ifBlank { stringResource(BusRes.string.bus_notice_qr_copy_link) }
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (copied) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (copied) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (!copied) {
                            Text(
                                text = stringResource(BusRes.string.bus_notice_qr_copy_link),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (failed) {
                    Text(
                        text = stringResource(BusRes.string.bus_notice_qr_failed),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                // ================= 3. 操作区（不进截图） =================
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
}

/**
 * 海报副标题摘要。
 *
 * 三个来源按可靠性排序：
 * 1. **编号小标题**（西安体裁「一、调整23路」）：取顿号后的正文再以「 · 」拼接，
 *    得到「调整23路 · 调整50路 · 调整157路」——比只列线路号更能说明「调整了什么」；
 *    只认带「、」的小标题，乌鲁木齐体裁的「PART 02」「新增站点」不会被误当成线路摘要。
 * 2. 隐藏域 `#hidzy` 的涉及线路（如「23路、50路、157路」），没有可用小标题时退回这里。
 * 3. 首段正文的前 48 个字，保证「临时停运」这类无小标题、无线路号的公告也有摘要。
 */
internal fun noticeRouteSummary(article: NoticeArticle): String {
    val fromHeadings = article.sections
        .filterIsInstance<NoticeSection.Heading>()
        .map { it.text.trim() }
        .filter { it.contains('、') }
        .map { it.substringAfter('、').trim() }
        .filter { it.isNotEmpty() }
        .distinct()
    if (fromHeadings.isNotEmpty()) return fromHeadings.joinToString(" · ")

    if (article.relatedLines.isNotEmpty()) return article.relatedLines.joinToString(" · ")

    return article.sections
        .filterIsInstance<NoticeSection.Paragraph>()
        .firstOrNull()
        ?.text
        .orEmpty()
        .trim()
        .take(48)
}

/**
 * Compose `ImageBitmap` → PNG 字节。
 *
 * 必须走平台实现：Android 上 `ImageBitmap` 背后是 `android.graphics.Bitmap`（用 compress），
 * iOS 上是 Skia 的 `Bitmap`（用 Skia 的 PNG 编码）。commonMain 没有统一的编码 API。
 */
expect fun ImageBitmap.encodeToPngBytes(): ByteArray?
