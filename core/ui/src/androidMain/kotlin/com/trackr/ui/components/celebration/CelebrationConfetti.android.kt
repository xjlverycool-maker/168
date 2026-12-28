package com.trackr.ui.components.celebration

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import com.trackr.ui.animation.LocalAnimationEnabled
import nl.dionsegijn.konfetti.compose.KonfettiView
import nl.dionsegijn.konfetti.compose.rememberKonfettiState
import nl.dionsegijn.konfetti.compose.rememberReduceMotion
import nl.dionsegijn.konfetti.core.Party
import nl.dionsegijn.konfetti.core.Position
import nl.dionsegijn.konfetti.core.emitter.Emitter
import nl.dionsegijn.konfetti.core.models.Shape
import java.util.concurrent.TimeUnit

/** 测试用 tag：验证关闭动画时不挂载粒子画布、开启时能正常渲染。 */
internal const val CELEBRATION_CONFETTI_TAG = "celebration_confetti"

@Composable
actual fun CelebrationConfettiOverlay(triggerKey: Any?, modifier: Modifier) {
    val animationEnabled = LocalCelebrationAnimationEnabled.current
    val globalAnimationsEnabled = LocalAnimationEnabled.current
    val reduceMotion = rememberReduceMotion()
    if (!animationEnabled || !globalAnimationsEnabled || reduceMotion || triggerKey == null) return

    val state = rememberKonfettiState()
    val colorScheme = MaterialTheme.colorScheme
    val colors = remember(
        colorScheme.primary,
        colorScheme.tertiary,
        colorScheme.secondary,
        colorScheme.primaryContainer,
    ) {
        listOf(
            colorScheme.primary,
            colorScheme.tertiary,
            colorScheme.secondary,
            colorScheme.primaryContainer,
        ).map { it.toArgb() }
    }
    // 喷发前等一帧再读取：主题方案导入会同时切换整套配色，保证 Party 拿到重组后的最新 colorScheme
    val latestColors by rememberUpdatedState(colors)
    val keyTag = triggerKey.toString()
    // 旋转 / 进程内重建后恢复已消费的事件 ID，避免同一事件重复喷射
    var handledKey by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(keyTag) {
        if (handledKey == keyTag) return@LaunchedEffect
        handledKey = keyTag
        withFrameNanos { }
        state.start(
            Party(
                spread = 360,
                speed = 0f,
                maxSpeed = 28f,
                damping = 0.9f,
                colors = latestColors,
                shapes = listOf(Shape.Square, Shape.Circle, Shape.Polygon.STAR),
                timeToLive = 2200L,
                fadeOutEnabled = true,
                position = Position.Relative(0.5, 0.22),
                emitter = Emitter(duration = 120, TimeUnit.MILLISECONDS).max(85),
            )
        )
    }

    KonfettiView(
        state = state,
        modifier = modifier.fillMaxSize().testTag(CELEBRATION_CONFETTI_TAG),
        onPartyEnded = { activeParties ->
            // 最后一场也结束了：立刻释放内部状态，粒子不再请求下一帧
            if (activeParties == 0) state.reset()
        },
    )
}
