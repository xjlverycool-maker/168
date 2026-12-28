package com.trackr.feature.bus.home

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.trackr.feature.bus.resources.Res as BusRes
import com.trackr.feature.bus.resources.bus_city_switched
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

/**
 * 公交页一次性副作用的 SnackbarHost。
 *
 * - 城市切换提示用高对比度反色胶囊（inverseSurface / inverseOnSurface、14dp 圆角），
 *   由页面 Scaffold 的 `snackbarHost` 槽挂载，配合底栏高度让开底部导航栏；
 * - 连续切换多个城市时先顶掉当前提示再显示新的，避免排队延迟；
 * - 文字默认自动换行，长辈大字号下不截断（交给 Material3 Snackbar 的文本布局与 SnackbarHost 的宽度约束）。
 */
@Composable
internal fun BusSideEffectSnackbarHost(
    sideEffects: Flow<BusSideEffect>,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(sideEffects) {
        var activeSnackbarJob: Job? = null
        sideEffects.collect { effect ->
            when (effect) {
                is BusSideEffect.CitySwitched -> {
                    val message = getString(BusRes.string.bus_city_switched, effect.cityName)
                    // 先立即顶掉正在显示的旧提示，再取消旧的 showSnackbar 等待，避免新提示排到队列后面
                    snackbarHostState.currentSnackbarData?.dismiss()
                    activeSnackbarJob?.cancel()
                    activeSnackbarJob = launch {
                        snackbarHostState.showSnackbar(
                            message = message,
                            duration = SnackbarDuration.Short
                        )
                    }
                }
            }
        }
        activeSnackbarJob?.cancel()
    }

    SnackbarHost(hostState = snackbarHostState, modifier = modifier) { data ->
        Snackbar(
            snackbarData = data,
            modifier = Modifier.padding(horizontal = 16.dp),
            shape = RoundedCornerShape(14.dp),
            containerColor = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface
        )
    }
}
