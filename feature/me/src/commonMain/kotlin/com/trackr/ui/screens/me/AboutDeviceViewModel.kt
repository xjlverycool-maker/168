package com.trackr.ui.screens.me

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.domain.platform.DeviceInfo
import com.trackr.core.domain.platform.DeviceInfoProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 「关于本机」页状态。
 *
 * @param supported 当前平台有没有本机信息采集能力；iOS 不绑定 provider，显示不支持说明（正常情况下入口也不显示）
 * @param loading 是否正在采集
 * @param loaded 是否已完成过一次采集（刷新时保留旧数据，不闪回加载态）
 */
data class AboutDeviceUiState(
    val supported: Boolean = true,
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val info: DeviceInfo = DeviceInfo(),
) {
    val headerTitle: String get() = info.headerTitle()
    val osBadge: String get() = info.osBadge()
    val sections: List<DeviceInfoSection> get() = buildDeviceInfoSections(info)
    val copyText: String get() = formatDeviceInfoText(info)
}

sealed interface AboutDeviceEvent {
    data object Back : AboutDeviceEvent
    data object Retry : AboutDeviceEvent
}

/**
 * 「关于本机」页 ViewModel：只在页面进入前台 / 配置变化后采集一次，避免每次重组都读系统 API。
 * 采集异常在 provider 与这里各兜一层，失败时展示全「未知」，不崩溃。
 */
class AboutDeviceViewModel(private val provider: DeviceInfoProvider?) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AboutDeviceUiState(
            supported = provider != null,
            loading = provider != null,
        )
    )
    val uiState: StateFlow<AboutDeviceUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    /** 页面回到前台（含旋转后重建 / 从系统设置返回）：重新采集，让分辨率、刷新率等与当前一致 */
    fun onScreenResumed() {
        refresh()
    }

    fun refresh() {
        val source = provider ?: return
        if (loadJob?.isActive == true) return
        _uiState.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            val info = try {
                source.collect()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                DeviceInfo()
            }
            _uiState.update { it.copy(loading = false, loaded = true, info = info) }
        }
    }

    fun onEvent(event: AboutDeviceEvent) {
        when (event) {
            AboutDeviceEvent.Retry -> refresh()
            AboutDeviceEvent.Back -> Unit
        }
    }
}
