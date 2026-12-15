/*
 * 公告详情页：结构化渲染为主，WebView 兜底。
 *
 * 这一版补齐了三件之前缺的事（对照车来了官方 App 与网页端）：
 * 1. **作者与日期显式可见**：顶栏标题下固定一行「车来了 · 2026年12月1日」，正文底部再给来源机构。
 * 2. **图片全量渲染**：不再按 `/universe/` 过滤，头部 banner、正文线路图、尾部 GIF 都进内容流；
 *    GIF 由 coil-gif 播动图，并标「动图」角标。
 * 3. **官方分享能力**：右上角分享进入 M3 底栏（朋友圈 / 微信 / QQ / QQ空间 / 二维码 / 系统分享 / 取消），
 *    参数与 `cllforshare.js` 一致（标题、涉及线路、链接、封面）。
 *
 * 多图查看器对标网页端的 PhotoSwipe：左右翻页 + 双击/双指缩放，缩小状态下才允许翻页，
 * 避免「想拖动看细节结果翻到下一张」。
 */
package com.trackr.feature.bus.notice

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.ImageLoader
import coil3.compose.SubcomposeAsyncImage
import com.trackr.core.designsystem.resources.Res as DsRes
import com.trackr.core.designsystem.resources.ic_back
import com.trackr.core.designsystem.resources.ic_close
import com.trackr.core.designsystem.resources.ic_share
import com.trackr.core.designsystem.theme.adaptiveImageShape
import com.trackr.core.model.NoticeArticle
import com.trackr.core.model.NoticeChangeType
import com.trackr.core.model.NoticeSection
import com.trackr.feature.bus.resources.Res as BusRes
import com.trackr.feature.bus.resources.bus_notice_change_added
import com.trackr.feature.bus.resources.bus_notice_change_modified
import com.trackr.feature.bus.resources.bus_notice_change_moved
import com.trackr.feature.bus.resources.bus_notice_change_removed
import com.trackr.feature.bus.resources.bus_notice_change_renamed
import com.trackr.feature.bus.resources.bus_notice_detail_failed
import com.trackr.feature.bus.resources.bus_notice_detail_open_original
import com.trackr.feature.bus.resources.bus_notice_detail_related
import com.trackr.feature.bus.resources.bus_notice_detail_retry
import com.trackr.feature.bus.resources.bus_notice_detail_share
import com.trackr.feature.bus.resources.bus_notice_detail_source
import com.trackr.feature.bus.resources.bus_notice_image_failed
import com.trackr.feature.bus.resources.bus_notice_image_gif
import com.trackr.feature.bus.resources.bus_notice_list_title
import com.trackr.feature.bus.resources.bus_notice_share_copied
import com.trackr.feature.bus.resources.bus_notice_share_failed
import com.trackr.feature.bus.resources.bus_notice_share_launched
import com.trackr.feature.bus.resources.bus_notice_share_missing
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

/**
 * @param shareHandler 平台分享（Android Intent / iOS UIActivityViewController）
 * @param imageLoader 公告图片加载器（Coil，复用 Ktor HttpClient）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoticeDetailScreen(
    state: NoticeDetailUiState,
    fallbackTitle: String,
    fallbackTime: String,
    imageLoader: ImageLoader,
    shareHandler: PlatformShareHandler,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    // 「查看原文」是页内开关，不进 ViewModel：它不改变数据，只是换一种展示方式
    var showOriginal by remember(state) { mutableStateOf(false) }
    var showShareSheet by remember(state) { mutableStateOf(false) }
    var showQrPoster by remember(state) { mutableStateOf(false) }
    // 多图查看器：null = 关闭，0 起 = 当前页
    var previewIndex by remember(state) { mutableStateOf<Int?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val launchedText = stringResource(BusRes.string.bus_notice_share_launched)
    val copiedText = stringResource(BusRes.string.bus_notice_share_copied)
    val missingText = stringResource(BusRes.string.bus_notice_share_missing)
    val failedText = stringResource(BusRes.string.bus_notice_share_failed)

    val article = (state as? NoticeDetailUiState.Ready)?.article
    val title = article?.title ?: fallbackTitle
    // 顶栏固定显示「作者 · 发布日期」：官方 App 在列表和详情都把这两个信息露出来，
    // 用户判断「这是谁发的、什么时候发的」靠的就是这一行
    val metaLine = listOf(article?.author.orEmpty(), article?.publishDate.orEmpty())
        .filter { it.isNotBlank() }
        .joinToString(" · ")
        .ifBlank { fallbackTime }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Column {
                        Text(
                            text = title.ifBlank { stringResource(BusRes.string.bus_notice_list_title) },
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (metaLine.isNotBlank()) {
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.labelLarge,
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
                actions = {
                    if (article != null) {
                        if (!showOriginal) {
                            TextButton(onClick = { showOriginal = true }) {
                                Text(stringResource(BusRes.string.bus_notice_detail_open_original))
                            }
                        }
                        IconButton(onClick = { showShareSheet = true }) {
                            Icon(
                                imageVector = vectorResource(DsRes.drawable.ic_share),
                                contentDescription = stringResource(BusRes.string.bus_notice_detail_share)
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { innerPadding ->
        val contentModifier = Modifier.fillMaxSize().padding(innerPadding)
        when {
            showOriginal && article != null -> {
                PlatformWebView(url = article.url, modifier = contentModifier)
            }

            state is NoticeDetailUiState.Loading -> {
                Box(contentModifier, contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            state is NoticeDetailUiState.NeedsWebView -> {
                PlatformWebView(url = state.url, modifier = contentModifier)
            }

            state is NoticeDetailUiState.Failed -> {
                NoticeFailure(modifier = contentModifier, onRetry = onRetry)
            }

            article != null -> {
                NoticeContent(
                    article = article,
                    imageLoader = imageLoader,
                    onPreview = { index -> previewIndex = index },
                    modifier = contentModifier
                )

                if (showShareSheet) {
                    NoticeShareSheet(
                        visible = true,
                        onDismiss = { showShareSheet = false },
                        onSelect = { channel ->
                            showShareSheet = false
                            if (channel == NoticeShareChannel.QR_CODE) {
                                showQrPoster = true
                            } else {
                                val result = shareHandler.shareLink(
                                    channel = channel,
                                    title = article.title,
                                    description = article.shareDescription,
                                    url = article.url
                                )
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        when (result) {
                                            NoticeShareResult.Launched -> launchedText
                                            NoticeShareResult.CopiedOnly -> copiedText
                                            NoticeShareResult.TargetMissing -> missingText
                                            NoticeShareResult.Failed -> failedText
                                        }
                                    )
                                }
                            }
                        }
                    )
                }

                if (showQrPoster) {
                    QrSharePosterDialog(
                        article = article,
                        onDismiss = { showQrPoster = false },
                        // 复制完整链接走平台契约：Android 用 ClipboardManager，iOS 用 UIPasteboard
                        onCopyLink = { url -> shareHandler.copyText(url) },
                        onShareImage = { bytes ->
                            val result = shareHandler.shareImage(
                                channel = NoticeShareChannel.SYSTEM,
                                pngBytes = bytes,
                                fileName = article.title,
                                title = article.title
                            )
                            showQrPoster = false
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    when (result) {
                                        NoticeShareResult.Launched -> launchedText
                                        NoticeShareResult.CopiedOnly -> copiedText
                                        NoticeShareResult.TargetMissing -> missingText
                                        NoticeShareResult.Failed -> failedText
                                    }
                                )
                            }
                        },
                        onSaveImage = { bytes ->
                            shareHandler.saveImageToGallery(
                                pngBytes = bytes,
                                fileName = "车来了公告_${article.title}.png"
                            )
                        },
                        onNotifySaveResult = { result -> shareHandler.notifySaveResult(result) },
                        onOpenGallery = { mediaUri -> shareHandler.openSystemGallery(mediaUri) }
                    )
                }

                previewIndex?.let { index ->
                    NoticeImageViewerDialog(
                        images = article.images,
                        initialIndex = index,
                        imageLoader = imageLoader,
                        onDismiss = { previewIndex = null }
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeFailure(modifier: Modifier, onRetry: () -> Unit) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 32.dp)
        ) {
            Text(
                text = stringResource(BusRes.string.bus_notice_detail_failed),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FilledTonalButton(onClick = onRetry) {
                Text(stringResource(BusRes.string.bus_notice_detail_retry))
            }
        }
    }
}

@Composable
private fun NoticeContent(
    article: NoticeArticle,
    imageLoader: ImageLoader,
    onPreview: (Int) -> Unit,
    modifier: Modifier
) {
    // 图片在 sections 里是混排的，预览器需要「第几张图」，所以先建 URL → 序号 的映射
    val imageIndexByUrl = remember(article) {
        article.images.mapIndexed { index, image -> image.url to index }.toMap()
    }
    // 新解析结果里落款已经是 sections 中的 SourceSignOff，按 DOM 顺序排在尾部 GIF 之前；
    // 只有旧缓存/手工模型缺这个区块时，才退回列表末尾兜底，避免来源完全消失
    val hasSourceSignOff = article.sections.any { it is NoticeSection.SourceSignOff }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (article.relatedLines.isNotEmpty()) {
            item(key = "related") {
                RelatedLines(lines = article.relatedLines)
            }
        }
        items(article.sections.size, key = { "section-$it" }) { index ->
            val section = article.sections[index]
            when (section) {
                is NoticeSection.Heading -> HeadingBlock(text = section.text)
                is NoticeSection.Paragraph -> ParagraphBlock(text = section.text)
                is NoticeSection.Image -> {
                    NoticeImageCard(
                        image = section,
                        imageLoader = imageLoader,
                        onPreview = { onPreview(imageIndexByUrl[section.url] ?: 0) }
                    )
                }
                is NoticeSection.StationChange -> StationChangeCard(change = section)
                is NoticeSection.DataTable -> NoticeTableCard(table = section)
                is NoticeSection.SourceSignOff -> SourceSignOffBlock(text = section.text)
            }
        }
        if (!hasSourceSignOff && article.source.isNotBlank()) {
            item(key = "source_fallback") {
                SourceSignOffBlock(
                    text = stringResource(BusRes.string.bus_notice_detail_source, article.source)
                )
            }
        }
    }
}

/** 涉及线路：药丸横排，换行自动流式排列 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RelatedLines(lines: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(BusRes.string.bus_notice_detail_related),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            lines.forEach { line ->
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = line,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HeadingBlock(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, start = 4.dp)
    )
}

@Composable
private fun ParagraphBlock(text: String) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        // 首行缩进 2em、18sp/27sp（1.5 倍行高）、线路号与日期票制高亮统一封装在组件里
        HighlightedNoticeText(
            text = text,
            modifier = Modifier.padding(16.dp)
        )
    }
}

/**
 * 公文落款（如「来源：上海交通」）：右对齐、不套卡片。
 *
 * 官方 H5 里它是正文末尾、尾部 GIF 之前的一行 `<p style="text-align: right">`，
 * 组件由 [NoticeSection.SourceSignOff] 按 DOM 顺序触发，而不是固定挂在列表最底部。
 */
@Composable
internal fun SourceSignOffBlock(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge.copy(
            fontSize = 16.sp,
            lineHeight = 24.sp
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.End,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 8.dp, end = 4.dp)
    )
}

/**
 * 站点变更块。
 *
 * 五种类型各自对应一组 M3 色彩角色，取消的站点加删除线——不是装饰：
 * 公告里「取消」和「新增」常在同一篇里成对出现，只用文字区分很容易看反。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StationChangeCard(change: NoticeSection.StationChange) {
    val container = when (change.type) {
        NoticeChangeType.ADDED -> MaterialTheme.colorScheme.primaryContainer
        NoticeChangeType.REMOVED -> MaterialTheme.colorScheme.errorContainer
        NoticeChangeType.MODIFIED -> MaterialTheme.colorScheme.tertiaryContainer
        NoticeChangeType.RENAMED -> MaterialTheme.colorScheme.secondaryContainer
        NoticeChangeType.MOVED -> MaterialTheme.colorScheme.secondaryContainer
    }
    val content = when (change.type) {
        NoticeChangeType.ADDED -> MaterialTheme.colorScheme.onPrimaryContainer
        NoticeChangeType.REMOVED -> MaterialTheme.colorScheme.onErrorContainer
        NoticeChangeType.MODIFIED -> MaterialTheme.colorScheme.onTertiaryContainer
        NoticeChangeType.RENAMED, NoticeChangeType.MOVED -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val typeLabel = when (change.type) {
        NoticeChangeType.ADDED -> stringResource(BusRes.string.bus_notice_change_added)
        NoticeChangeType.REMOVED -> stringResource(BusRes.string.bus_notice_change_removed)
        NoticeChangeType.MODIFIED -> stringResource(BusRes.string.bus_notice_change_modified)
        NoticeChangeType.RENAMED -> stringResource(BusRes.string.bus_notice_change_renamed)
        NoticeChangeType.MOVED -> stringResource(BusRes.string.bus_notice_change_moved)
    }

    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = container) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = content.copy(alpha = 0.12f)) {
                    Text(
                        text = typeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = content,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = change.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = content
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                change.stations.forEach { station ->
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface) {
                        Text(
                            text = station,
                            style = MaterialTheme.typography.labelLarge,
                            color = content,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 公告配图容器圆角：统一走设计系统标准 `min(24dp, 短边 × 15%)`，不切原图自带圆角与描边 */
internal val NoticeImageShape: RoundedCornerShape = adaptiveImageShape()

/** 正文配图卡片：Coil 负责加载、缓存、GIF 动图；这里只管占位、失败态与点击放大 */
@Composable
private fun NoticeImageCard(
    image: NoticeSection.Image,
    imageLoader: ImageLoader,
    onPreview: () -> Unit
) {
    Surface(
        shape = NoticeImageShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box {
            SubcomposeAsyncImage(
                model = image.url,
                imageLoader = imageLoader,
                contentDescription = image.caption.ifBlank { "公告配图" },
                contentScale = ContentScale.FillWidth,
                // 不写死最小高度：官方头部横幅 694×91、尾部 GIF 961×231，写死 min=120dp
                // 会把两张宽幅横图都撑出大片留白。FillWidth 按固有宽高比自然定高，
                // 横幅约 47dp（对齐截图里的约 50px），尾部 GIF 约 86dp 保持横幅比例。
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(image.url) { detectTapGestures { onPreview() } },
                loading = { NoticeImagePlaceholder() },
                error = {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(BusRes.string.bus_notice_image_failed),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
            if (image.isAnimated) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                    modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                ) {
                    Text(
                        text = stringResource(BusRes.string.bus_notice_image_gif),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeImagePlaceholder() {
    Box(
        modifier = Modifier.fillMaxWidth().height(160.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp))
    }
}

/**
 * 全屏多图查看器（对标网页端 PhotoSwipe）。
 *
 * 交互约定：缩小状态下左右滑动翻页；放大后拖动看细节、不再翻页（避免误触）。
 * 双击在 1x 与 2.5x 之间切换，松手缩到 1x 以下自动回弹。
 */
@Composable
private fun NoticeImageViewerDialog(
    images: List<NoticeSection.Image>,
    initialIndex: Int,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit
) {
    if (images.isEmpty()) return
    val pagerState = rememberPagerState(initialPage = initialIndex.coerceIn(0, images.lastIndex)) {
        images.size
    }
    var zoomed by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.96f))) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !zoomed,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val image = images[page]
                ZoomableImage(
                    url = image.url,
                    imageLoader = imageLoader,
                    onZoomChanged = { zoomed = it },
                    onTapWhenFitted = onDismiss
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp).align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.weight(1f))
                if (images.size > 1) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${images.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(
                    onClick = onDismiss,
                    colors = androidx.compose.material3.IconButtonDefaults.iconButtonColors(
                        containerColor = Color.White.copy(alpha = 0.16f),
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = vectorResource(DsRes.drawable.ic_close),
                        contentDescription = "关闭"
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomableImage(
    url: String,
    imageLoader: ImageLoader,
    onZoomChanged: (Boolean) -> Unit,
    onTapWhenFitted: () -> Unit
) {
    var targetScale by remember(url) { mutableFloatStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
        label = "noticeImageScale"
    )
    val isZoomed = scale > 1.02f
    // 在组合期回调父级会触发「写状态→重组→再写」的循环，放到副作用里
    androidx.compose.runtime.LaunchedEffect(isZoomed) { onZoomChanged(isZoomed) }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (targetScale * zoomChange).coerceIn(1f, 4.5f)
        targetScale = next
        offset = if (next > 1f) {
            val maxX = (containerSize.width * (next - 1f)) / 2f
            val maxY = (containerSize.height * (next - 1f)) / 2f
            Offset(
                x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                y = (offset.y + panChange.y).coerceIn(-maxY, maxY)
            )
        } else {
            Offset.Zero
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(url) {
                detectTapGestures(
                    onDoubleTap = {
                        if (targetScale > 1.2f) {
                            targetScale = 1f
                            offset = Offset.Zero
                        } else {
                            targetScale = 2.5f
                        }
                    },
                    onTap = { if (targetScale <= 1.05f) onTapWhenFitted() }
                )
            }
            .then(if (isZoomed) Modifier.transformable(transformState) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        SubcomposeAsyncImage(
            model = url,
            imageLoader = imageLoader,
            contentDescription = "公告大图",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            loading = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
            },
            error = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(BusRes.string.bus_notice_image_failed),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        )
    }
}
