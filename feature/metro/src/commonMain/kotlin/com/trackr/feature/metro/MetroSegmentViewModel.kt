package com.trackr.feature.metro

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.provider.TransitProviderCoordinator
import com.trackr.core.data.repository.MetroRepository
import com.trackr.core.data.repository.SettingsRepository
import com.trackr.core.model.MetroLine
import com.trackr.core.model.findByCityCode
import com.trackr.core.model.findMetroCity
import com.trackr.core.model.isValidMetroRgb
import com.trackr.core.model.normalizeMetroLineName
import com.trackr.core.navigation.ScreenKey
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 地铁段线路全程资料（来自已有地铁线网仓库，不是算路区间）：全程首末站与全站表。
 * 线路识别色不取这里的静态色值，而是由规则端点实时请求得到。
 */
data class MetroSegmentLineInfo(
    val fullStart: String,
    val fullEnd: String,
    val stops: List<String>
)

data class MetroSegmentUiState(
    val lineInfo: MetroSegmentLineInfo? = null,
    val lineColorRgb: String = "",
    val lineColors: Map<String, String> = emptyMap(),
    val isLoading: Boolean = false
)

/**
 * 加载地铁段所属线路的全程资料与实时识别色。
 *
 * 算路明文里的 `start_station` / `final_station` 在不同上游语义不一致，不能当作「线路全程首末站」；
 * 全程站表按线路名从已有线网读取。线路识别色由当前数据源规则里的实时端点请求获得，按线路名取
 * 服务端当前 RGB；服务端调整线路色或升级版本后下一次进入即生效，客户端不保存任何色值常量。
 * 规则未声明或请求失败时退回算路明文自带的实时色值，再缺失则由页面退回主题色。
 */
class MetroSegmentViewModel(
    private val key: ScreenKey.MetroSegment,
    private val repository: MetroRepository,
    private val coordinator: TransitProviderCoordinator,
    private val settings: SettingsRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(MetroSegmentUiState(isLoading = true))
    val uiState: StateFlow<MetroSegmentUiState> = _uiState.asStateFlow()

    init {
        loadLineInfo()
    }

    private fun loadLineInfo() {
        viewModelScope.launch {
            val cities = repository.getCities().getOrNull().orEmpty()
            val city = key.cityId.trim().takeIf { it.isNotEmpty() }?.let { cities.findByCityCode(it) }
                ?: cities.findMetroCity(settings.selectedCity.value)
            val networkDeferred = async { city?.let { repository.getNetwork(it).getOrNull() } }
            val colors = coordinator.getMetroLineColors(settings.selectedCity.value)
            val network = networkDeferred.await()
            val line = network?.findLine(key.lineName)
            val rgb = colors[normalizeMetroLineName(key.lineName)]
                ?: key.lineColor.trim().takeIf { isValidMetroRgb(it) }.orEmpty()
            _uiState.value = MetroSegmentUiState(
                lineInfo = line?.takeIf { it.stops.size >= 2 }?.let { l ->
                    MetroSegmentLineInfo(
                        fullStart = l.stops.first().name,
                        fullEnd = l.stops.last().name,
                        stops = l.stops.map { it.name }
                    )
                },
                lineColorRgb = rgb,
                lineColors = colors,
                isLoading = false
            )
        }
    }
}

/** 线路名可能是「2号线」或「地铁2号线」，两种写法都对齐到线网线路。 */
private fun com.trackr.core.model.MetroNetwork.findLine(name: String): MetroLine? {
    val core = name.trim().removePrefix("地铁")
    return lines.firstOrNull { it.name == core || it.fullName == name }
        ?: lines.firstOrNull { it.name == name || it.fullName == "地铁$core" }
}
