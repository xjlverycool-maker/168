@file:OptIn(ExperimentalMaterial3Api::class)

package com.trackr.ui.screens.me

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.action_back
import com.trackr.core.designsystem.resources.ic_back
import com.trackr.feature.me.resources.Res as MeRes
import com.trackr.feature.me.resources.me_predictive_back_preview
import com.trackr.feature.me.resources.predictive_back_preview_caption
import com.trackr.feature.me.resources.predictive_back_preview_error
import com.trackr.feature.me.resources.predictive_back_preview_image_desc
import com.trackr.feature.me.resources.predictive_back_preview_loading
import com.trackr.feature.me.resources.predictive_back_preview_retry
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

/**
 * 官方文档「添加对预测性返回手势的支持」里图 1 的动画外链（Android Developers 中文站）。
 * 页面直接播放这份远程 GIF，不在包内打包图片资源。
 */
const val PREDICTIVE_BACK_PREVIEW_URL =
    "https://developer.android.google.cn/static/images/about/versions/13/predictive-back-nav-home.gif?hl=zh-cn"

/** 官方 GIF 原始尺寸 512×992：按原比例给容器定高，避免拉伸或裁切。 */
private const val PREDICTIVE_BACK_PREVIEW_ASPECT_RATIO = 512f / 992f

/**
 * 「返回手势动画预览」页（从「我的 → 交互体验优化」进入）。
 *
 * 页面主体是一张卡片：内部用 Coil 渲染 [PREDICTIVE_BACK_PREVIEW_URL] 的远程 GIF（会动起来），
 * 下方紧跟官方图注「图 1. 预测性返回手势在手机上的视觉效果和风格模拟」。
 * 加载中显示进度圈与提示；失败（无网络、超时、地址不可达）显示说明与「重试」按钮，
 * 重试通过更换请求的内存缓存键触发 Coil 重新拉取。
 *
 * [imageLoader] 复用应用级单例（`:feature:bus` 公告图片那套：Ktor 网络层 + Android/iOS GIF 解码器），
 * 避免在「我的」页签再建一条网络栈与第二份内存缓存。
 */
@Composable
fun PredictiveBackPreviewScreen(
    imageLoader: ImageLoader,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val platformContext = LocalPlatformContext.current
    val request = remember(platformContext, attempt) {
        ImageRequest.Builder(platformContext)
            .data(PREDICTIVE_BACK_PREVIEW_URL)
            // 重试时换缓存键，确保 Coil 重新发起请求而不是复用上一次失败/进行中的结果
            .memoryCacheKey("$PREDICTIVE_BACK_PREVIEW_URL#attempt=$attempt")
            .build()
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(MeRes.string.me_predictive_back_preview),
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = vectorResource(Res.drawable.ic_back),
                            contentDescription = stringResource(Res.string.action_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 400.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    SubcomposeAsyncImage(
                        model = request,
                        imageLoader = imageLoader,
                        contentDescription = stringResource(MeRes.string.predictive_back_preview_image_desc),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(PREDICTIVE_BACK_PREVIEW_ASPECT_RATIO)
                            .testTag("predictive_back_preview_image"),
                        loading = {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(28.dp),
                                        strokeWidth = 3.dp
                                    )
                                    Text(
                                        text = stringResource(MeRes.string.predictive_back_preview_loading),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("predictive_back_preview_loading")
                                    )
                                }
                            }
                        },
                        error = {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = stringResource(MeRes.string.predictive_back_preview_error),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.testTag("predictive_back_preview_error")
                                    )
                                    OutlinedButton(
                                        onClick = { attempt += 1 },
                                        modifier = Modifier.testTag("predictive_back_preview_retry")
                                    ) {
                                        Text(text = stringResource(MeRes.string.predictive_back_preview_retry))
                                    }
                                }
                            }
                        }
                    )
                }

                Text(
                    text = stringResource(MeRes.string.predictive_back_preview_caption),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .padding(top = 16.dp, start = 8.dp, end = 8.dp)
                        .testTag("predictive_back_preview_caption")
                )
            }
        }
    }
}
