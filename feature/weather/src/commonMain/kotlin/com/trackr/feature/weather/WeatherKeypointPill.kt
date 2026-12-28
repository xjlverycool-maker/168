package com.trackr.feature.weather

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.ui.animation.LocalAnimationEnabled

/**
 * 顶部 Hero 关键天气提醒胶囊（短临 / 小时级）：
 * - 文案来自 `forecast_keypoint` → `hourly.description` → `minutely.description` 三级回退（见 [WeatherLogic]），
 *   为空时整体不组合、不留占位；
 * - 白色胶囊（`surfaceContainerLowest` + `0.5.dp outlineVariant` 细描边），左侧 `TrackrIcons.Clock` 矢量图标，
 *   零 Emoji、零硬编码色值；`CircleShape` 配合 `maxLines = 2` 在长文案 / 长辈模式大字号下自动撑高不截断重叠；
 * - 文案切换走垂直淡入淡出过渡，严格受 [LocalAnimationEnabled] 门控（测试 / 减弱动画时瞬时替换，不阻塞 `waitForIdle`）。
 */
@Composable
fun WeatherKeypointPill(
    keypointText: String,
    modifier: Modifier = Modifier,
) {
    val text = keypointText.trim()
    if (text.isEmpty()) return

    val animationsEnabled = LocalAnimationEnabled.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("weather_forecast_keypoint_pill"),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            width = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = TrackrIcons.Clock,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            if (animationsEnabled) {
                AnimatedContent(
                    targetState = text,
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                    transitionSpec = {
                        (fadeIn(tween(180, easing = FastOutSlowInEasing)) +
                            slideInVertically(tween(180, easing = FastOutSlowInEasing)) { height -> height / 3 })
                            .togetherWith(
                                fadeOut(tween(120, easing = FastOutSlowInEasing)) +
                                    slideOutVertically(tween(120, easing = FastOutSlowInEasing)) { height -> -height / 3 }
                            )
                            .using(SizeTransform(clip = false))
                    },
                    label = "weather_forecast_keypoint",
                ) { targetText ->
                    KeypointLabel(text = targetText)
                }
            } else {
                KeypointLabel(
                    text = text,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun KeypointLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}
