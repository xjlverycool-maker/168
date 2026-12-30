/*
 * 公告二维码海报。
 *
 * 官方 jsApiList 里 `scanQRCode` 是被注释掉的——网页端只能扫码，不能生成码。
 * App 里把方向反过来更有用：生成这张公告的二维码，别人扫一下就能在自己手机上打开。
 *
 * 二维码本身用 qrcode-kotlin（纯 Kotlin 多平台）在后台线程直接渲成 PNG 字节，
 * 不在 UI 线程算矩阵、也不自己画定位图案；海报整块用 GraphicsLayer 截图导出，
 * 这样导出的图片和用户看到的一模一样，不需要两套排版代码。
 *
 * 版式来自经典「分享保存成图片」方案（本地 Flutter 项目 `chaoxingrc` 的 RepaintBoundary 分享卡），
 * 并针对 M3 Expressive 做了三处关键改造：
 * 1. **彻底消灭「外方内圆」**：录制截图的根节点是 100% 不透明、全直角的渐变画框底衬
 *    （`surfaceContainerHigh → surfaceContainer`，四周 20dp 均匀留白），带 28dp 圆角的海报卡片
 *    悬浮在画框正中；导出 PNG 在相册 / 微信 / 朋友圈里都是完整的「悬浮卡片画框」，
 *    不会出现白底贴边或圆角锯齿。
 * 2. **票根式版式**：正文与二维码区之间用左右半圆内凹缺口 + 水平虚线分割（Canvas 绘制）；
 *    顶部是卡内克制的品牌胶囊 + 日期胶囊，线路号渲染成 M3 Expressive 小胶囊（最多 6 个 + N）。
 * 3. **截图区外操作区**：复制原链接胶囊、保存到相册、分享海报图片与关闭按钮都在录制范围之外；
 *    导出的海报里不会出现点了没反应的按钮。
 *
 * 海报里不出现完整 URL：那串 `nt4web/202612/<32 位 hash>.html` 既点不了、单行又放不下；
 * 现在只展示干净域名（从公告链接里取 host），完整链接交给二维码与复制胶囊。
 */
package com.trackr.feature.bus.notice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.trackr.core.designsystem.resources.Res as DsRes
import com.trackr.core.designsystem.resources.ic_directions_bus
import com.trackr.core.designsystem.resources.ic_check
import com.trackr.core.designsystem.resources.ic_close
import com.trackr.core.designsystem.resources.ic_copy
import com.trackr.core.designsystem.resources.ic_download
import com.trackr.core.designsystem.resources.ic_share
import com.trackr.core.designsystem.resources.ic_warning
import com.trackr.core.model.NoticeArticle
import com.trackr.core.model.NoticeSection
import com.trackr.feature.bus.resources.Res as BusRes
import com.trackr.feature.bus.resources.bus_notice_qr_close
import com.trackr.feature.bus.resources.bus_notice_qr_copied
import com.trackr.feature.bus.resources.bus_notice_qr_copy_link
import com.trackr.feature.bus.resources.bus_notice_qr_failed
import com.trackr.feature.bus.resources.bus_notice_qr_hint
import com.trackr.feature.bus.resources.bus_notice_qr_open_gallery
import com.trackr.feature.bus.resources.bus_notice_qr_save
import com.trackr.feature.bus.resources.bus_notice_qr_save_failure
import com.trackr.feature.bus.resources.bus_notice_qr_save_success
import com.trackr.feature.bus.resources.bus_notice_qr_send
import com.trackr.feature.bus.resources.bus_notice_qr_title
import com.trackr.feature.bus.resources.ic_notice_logo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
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

/** 保存结果浮动提示条停留时长：3.5s 内用户来得及点「去相册查看」，又不至于长期遮挡弹窗 */
private const val SAVE_FEEDBACK_BANNER_MILLIS = 3_500L

/** 海报线路徽章最多展示 6 个，其余折叠成「+N」 */
internal const val MAX_POSTER_ROUTE_BADGES = 6

/** 标题每行可容纳的汉字数（16sp 正文字号下，按正文内宽约 236dp 估算的保守值） */
private const val POSTER_TITLE_CHARS_PER_LINE = 14

/** 地铁 / 公交线路号：`2号线`、`11号线`、`23路`、`M194路`；负向后顾避免把 `A23路` 拆开 */
private val POSTER_LINE_NUMBER = Regex("""(?<![0-9A-Za-z])(?:[A-Za-z]?\d+路|\d+号线)""")

/**
 * 主标题自适应字号。
 *
 * 海报正文内宽在 360dp 屏幕上约 236dp：21sp 一行的极限约 11 个汉字，12–13 字必须降到 18sp，
 * 否则 12 个汉字会排成「11 + 1」的孤字（截图里「排」单独掉到第二行就是这个原因）。
 * 14 字以上交给 [balancePosterTitle] 手动均分换行，字号统一 16sp。
 */
internal fun posterTitleFontSize(titleLength: Int): Int = when {
    titleLength <= 11 -> 21
    titleLength <= 13 -> 18
    else -> 16
}

/**
 * 标题防孤字：超过一行容量时按行数均分换行。
 *
 * `多条线路冬至祭扫保障安排`（12 字）字号降一档即可放下；更长的标题如果让 Text 自动折行，
 * 可能出现「W-1 字 + 1 字」的孤字。这里在 2/3 行之间均分插入 `\n`，保证每行长度差不超过 1。
 * 已经带换行、或超过 3 行容量的标题保持原样，由 `maxLines = 3` + 省略号兜底。
 */
internal fun balancePosterTitle(
    title: String,
    maxCharsPerLine: Int = POSTER_TITLE_CHARS_PER_LINE
): String {
    val clean = title.trim()
    if (clean.isEmpty() || clean.contains('\n') || clean.length <= maxCharsPerLine) return clean
    val lineCount = if (clean.length <= maxCharsPerLine * 2) 2 else 3
    if (clean.length > maxCharsPerLine * 3) return clean

    val base = clean.length / lineCount
    val extra = clean.length % lineCount
    return buildString {
        var index = 0
        repeat(lineCount) { line ->
            val count = base + if (line < extra) 1 else 0
            if (count > 0) {
                if (index > 0) append('\n')
                append(clean, index, index + count)
                index += count
            }
        }
    }
}

/**
 * 从公告里提取要展示的线路号徽章（去重、保持出现顺序）。
 *
 * 顺序：涉及线路（`#hidzy`，上海篇是 2/5/8/9/11/16/17/18 号线）→ 标题 → 摘要小标题 → 前 3 段正文。
 * 这样西安篇「一、调整23路」、混合体裁里的「M194路」都能被同一正则捞到，无需为每座城市写分支。
 */
internal fun noticeRouteTags(article: NoticeArticle): List<String> {
    val corpus = buildList {
        add(article.relatedLines.joinToString(" "))
        add(article.title)
        add(noticeRouteSummary(article))
        article.sections
            .filterIsInstance<NoticeSection.Paragraph>()
            .take(3)
            .forEach { add(it.text) }
    }.joinToString(" ")
    return POSTER_LINE_NUMBER.findAll(corpus).map { it.value }.distinct().toList()
}

/**
 * 二维码海报弹窗。
 *
 * @param onDismiss 关闭弹窗
 * @param onCopyLink 把完整原文链接写入系统剪贴板（由平台的 [PlatformShareHandler.copyText] 承担）
 * @param onShareImage 导出成功后的 PNG 字节，调用方交给 [PlatformShareHandler.shareImage]
 * @param onSaveImage 导出后的 PNG 字节写入系统相册，由调用方交给
 *   [PlatformShareHandler.saveImageToGallery]；成功带回 MediaStore Uri，失败带回具体原因
 * @param onNotifySaveResult 平台级保存反馈（Android Toast / iOS UINotificationFeedbackGenerator）
 * @param onOpenGallery 点击提示条「去相册查看」时直达系统相册（[PlatformShareHandler.openSystemGallery]）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QrSharePosterDialog(
    article: NoticeArticle,
    onDismiss: () -> Unit,
    onCopyLink: (String) -> Unit,
    onShareImage: (ByteArray) -> Unit,
    onSaveImage: suspend (ByteArray) -> SaveGalleryResult,
    onNotifySaveResult: (SaveGalleryResult) -> Unit,
    onOpenGallery: (String?) -> Unit
) {
    val graphicsLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val hapticFeedback = LocalHapticFeedback.current
    var exporting by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    // 保存结果：提示条文案取最后一次结果；visible 单独控制，让退出动画期间仍有内容可滑出
    var saveFeedback by remember { mutableStateOf<SaveGalleryResult?>(null) }
    var saveBannerVisible by remember { mutableStateOf(false) }
    var saveFeedbackKey by remember { mutableIntStateOf(0) }

    // 复制反馈 1.8s 后自动复位；重复点击会重置计时（key 变化重启 effect）
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_FEEDBACK_MILLIS.milliseconds)
            copied = false
        }
    }
    // 保存提示条 3.5s 后自动收起；每次新结果递增 key 重置计时（同值重复保存也能重新计时）
    LaunchedEffect(saveFeedbackKey) {
        if (saveFeedback != null) {
            delay(SAVE_FEEDBACK_BANNER_MILLIS.milliseconds)
            saveBannerVisible = false
        }
    }
    val posterFailedText = stringResource(BusRes.string.bus_notice_qr_failed)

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
    val routeSummary = remember(article) { noticeRouteSummary(article) }
    val routeTags = remember(article) { noticeRouteTags(article) }
    val displayTags = remember(routeTags) { routeTags.take(MAX_POSTER_ROUTE_BADGES) }
    val extraTags = routeTags.size - displayTags.size
    val balancedTitle = remember(article.title) { balancePosterTitle(article.title) }
    val titleFontSize = remember(article.title) {
        posterTitleFontSize(article.title.trim().length)
    }
    // 左栏宽度只够每行 9–10 个汉字：在「二维码」后主动换行，避免末尾「告」字孤悬第二行
    val qrHint = stringResource(BusRes.string.bus_notice_qr_hint)
        .replace("二维码", "二维码\n")

    // 画框底衬：柔和 M3 浅灰蓝垂直渐变；票根缺口用底部色保持一致
    val frameTopColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val frameBottomColor = MaterialTheme.colorScheme.surfaceContainer

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        /*
         * 整个弹窗必须有一层不透明容器，否则底部按钮会浮在公告正文和线路图上。
         * 海报卡片是唯一的截图区（GraphicsLayer 只录画框那一层），按钮全部在截图区外。
         *
         * 最外层 Box 用来挂顶部浮动提示条：提示条必须在 Dialog 自己的 Window 里，而不是主页面
         * Scaffold 的 SnackbarHost——Dialog 是独立悬浮 Window，主页面的 Snackbar 会被它盖住。
         */
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(30.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                // 顶部右上角关闭圆钮（不在截图范围内）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    FilledTonalIconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = vectorResource(DsRes.drawable.ic_close),
                            contentDescription = stringResource(BusRes.string.bus_notice_qr_close),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                // ================= 1. 可截图区域：全直角不透明画框 + 内部 28dp 圆角悬浮卡片 =================
                /*
                 * 录制根节点绝不能带透明圆角：`drawWithContent` 必须放在最外层（background / padding 之前），
                 * 这样 record 的才是「渐变画框 + 留白 + 卡片投影」整块矩形像素，导出图四周不透明、无锯齿。
                 * 若把圆角裁剪加在这一层，相册 / 朋友圈里就会出现「外方内圆」的白边割裂。
                 */
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawWithContent {
                            graphicsLayer.record { this@drawWithContent.drawContent() }
                            drawLayer(graphicsLayer)
                        }
                        .background(
                            Brush.verticalGradient(listOf(frameTopColor, frameBottomColor))
                        )
                        .padding(20.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        shadowElevation = 6.dp,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            // 卡片上半部分：品牌 / 日期胶囊 + 主标题 + 线路徽章
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                        modifier = Modifier.weight(1f, fill = false)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(
                                                imageVector = vectorResource(DsRes.drawable.ic_directions_bus),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = article.author.ifBlank { "公交出行公告" },
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    if (article.publishDate.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                                        ) {
                                            Text(
                                                text = article.publishDate,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }

                                Text(
                                    text = balancedTitle,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontSize = titleFontSize.sp,
                                        lineHeight = (titleFontSize * 1.35f).sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = (-0.3).sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )

                                if (displayTags.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        displayTags.forEach { tag ->
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer
                                                    .copy(alpha = 0.65f)
                                            ) {
                                                Text(
                                                    text = tag,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.padding(
                                                        horizontal = 8.dp,
                                                        vertical = 4.dp
                                                    )
                                                )
                                            }
                                        }
                                        if (extraTags > 0) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                                            ) {
                                                Text(
                                                    text = "+$extraTags",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(
                                                        horizontal = 8.dp,
                                                        vertical = 4.dp
                                                    )
                                                )
                                            }
                                        }
                                    }
                                } else if (routeSummary.isNotBlank()) {
                                    Text(
                                        text = routeSummary,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            // 票根式左右半圆内凹切口 + 水平虚线分割
                            TicketPerforatedDivider(
                                cutoutColor = frameBottomColor,
                                dashColor = MaterialTheme.colorScheme.outlineVariant
                            )

                            // 卡片下半部分：扫码提示 + 来源机构 + 干净域名 + 居中 Logo 高容错二维码
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = qrHint,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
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
                                    if (cleanDomain.isNotBlank()) {
                                        Text(
                                            text = cleanDomain,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                /*
                                 * 白底 + 细描边 + 轻投影托盘：让二维码看起来是嵌在票根上的独立元素。
                                 * 96dp 码区 / 8dp 内边距 / 18dp 中心图标的几何保持不变——
                                 * 目前 22.5% 的遮盖边长相对 zxing-cpp 实测的 48% 临界留有一倍余量。
                                 */
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color.White,
                                    shadowElevation = 2.dp,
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
                                                    painter = painterResource(BusRes.drawable.ic_notice_logo),
                                                    contentDescription = "公告发布者",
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

                // ================= 3. 操作区：保存到相册 + 分享海报图片（不进截图） =================
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            if (saving || exporting) return@FilledTonalButton
                            saving = true
                            failed = false
                            saveBannerVisible = false
                            scope.launch {
                                // 截图读取必须留在主线程；PNG 编码是 CPU 活，放 Default 不卡弹窗动画
                                val bitmap = runCatching { graphicsLayer.toImageBitmap() }.getOrNull()
                                val bytes = bitmap?.let { image ->
                                    withContext(Dispatchers.Default) {
                                        runCatching { image.encodeToPngBytes() }.getOrNull()
                                    }
                                }
                                val result = if (bytes == null || bytes.isEmpty()) {
                                    SaveGalleryResult.Failure(posterFailedText)
                                } else {
                                    runCatching { onSaveImage(bytes) }.getOrElse { throwable ->
                                        SaveGalleryResult.Failure(
                                            throwable.message?.takeIf { it.isNotBlank() }
                                                ?: posterFailedText
                                        )
                                    }
                                }
                                saving = false
                                saveFeedback = result
                                saveBannerVisible = true
                                saveFeedbackKey += 1
                                if (result is SaveGalleryResult.Success) {
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                                onNotifySaveResult(result)
                            }
                        },
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = CircleShape,
                        enabled = !saving && !exporting
                    ) {
                        if (saving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(
                                imageVector = vectorResource(DsRes.drawable.ic_download),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(BusRes.string.bus_notice_qr_save),
                            maxLines = 1
                        )
                    }

                    Button(
                        onClick = {
                            if (exporting || saving) return@Button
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
                        modifier = Modifier.weight(1f).height(46.dp),
                        shape = CircleShape,
                        enabled = !exporting && !saving
                    ) {
                        if (exporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                imageVector = vectorResource(DsRes.drawable.ic_share),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(BusRes.string.bus_notice_qr_send), maxLines = 1)
                    }
                }
            }
        }

            /*
             * 浮动提示条挂在 Dialog 根 Box 的最上层（后声明的子节点 → 绘制在卡片之上）：
             * 只在提示条自身范围内命中点击（「去相册查看」可点），其余区域不拦截事件，
             * 卡片的滚动/按钮与弹窗外暗色遮罩的点击关闭都不受影响。
             */
            DialogSaveFeedbackBanner(
                visible = saveBannerVisible,
                result = saveFeedback,
                onOpenGallery = onOpenGallery,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
    }
}

/**
 * 保存结果浮动提示条（M3 Expressive 胶囊）：
 * 高对比度反色底（成功 = inverseSurface / 失败 = errorContainer），顶部滑入、3.5s 后滑出；
 * 成功时附带「去相册查看」按钮，直接把 MediaStore Uri 交给 [PlatformShareHandler.openSystemGallery]。
 */
@Composable
internal fun DialogSaveFeedbackBanner(
    visible: Boolean,
    result: SaveGalleryResult?,
    onOpenGallery: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
        modifier = modifier
    ) {
        val current = result ?: return@AnimatedVisibility
        val success = current is SaveGalleryResult.Success
        Surface(
            shape = CircleShape,
            color = if (success) {
                MaterialTheme.colorScheme.inverseSurface
            } else {
                MaterialTheme.colorScheme.errorContainer
            },
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier.padding(
                    start = 16.dp,
                    end = if (success) 8.dp else 16.dp,
                    top = 8.dp,
                    bottom = 8.dp
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = vectorResource(
                        if (success) DsRes.drawable.ic_check else DsRes.drawable.ic_warning
                    ),
                    contentDescription = null,
                    tint = if (success) {
                        MaterialTheme.colorScheme.inversePrimary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    modifier = Modifier.size(20.dp)
                )

                Text(
                    text = when (current) {
                        is SaveGalleryResult.Success ->
                            stringResource(BusRes.string.bus_notice_qr_save_success)
                        is SaveGalleryResult.Failure ->
                            stringResource(BusRes.string.bus_notice_qr_save_failure, current.reason)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (success) {
                        MaterialTheme.colorScheme.inverseOnSurface
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                if (current is SaveGalleryResult.Success) {
                    TextButton(
                        onClick = { onOpenGallery(current.mediaUri) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = stringResource(BusRes.string.bus_notice_qr_open_gallery),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.inversePrimary
                        )
                    }
                }
            }
        }
    }
}

/**
 * 票根式左右半圆内凹切口 + 水平虚线分割。
 *
 * 两个用画框底色填充的半圆「咬」进卡片左右边缘，中间补一条 1dp 虚线：
 * 上半部分是公告信息、下半部分是二维码存根，形成公交出行通知票根的视觉语言。
 */
@Composable
private fun TicketPerforatedDivider(
    cutoutColor: Color,
    dashColor: Color
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp)
    ) {
        val radius = size.height / 2f
        val centerY = size.height / 2f
        val gap = 8.dp.toPx()

        drawLine(
            color = dashColor.copy(alpha = 0.7f),
            start = Offset(radius + gap, centerY),
            end = Offset(size.width - radius - gap, centerY),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
        )
        drawCircle(color = cutoutColor, radius = radius, center = Offset(0f, centerY))
        drawCircle(color = cutoutColor, radius = radius, center = Offset(size.width, centerY))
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
