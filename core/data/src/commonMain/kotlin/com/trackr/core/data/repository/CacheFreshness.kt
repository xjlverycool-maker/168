package com.trackr.core.data.repository

import com.trackr.core.model.TransitCity
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 静态数据最近一次读取的缓存状态（城市列表、全城线路等）。
 *
 * @property fromCache true 表示最近一次返回的是缓存旧值（磁盘种子或内存 stale），界面可提示「缓存数据 · 更新于…」；
 *   后台刷新成功后会变成 false 并带新的抓取时间
 * @property fetchedAtMillis 这份数据原始抓取时的墙钟时间（毫秒）；0 表示随包内置基线（不显示「更新于…」）
 */
data class CacheFreshness(
    val fromCache: Boolean,
    val fetchedAtMillis: Long
)

/** [RealtimeRepository.cacheFreshness] 的 key */
object CacheFreshnessKeys {
    /** 数据源支持的城市列表 */
    const val CITIES = "cities"

    /**
     * 某城市的全城线路列表。用 [TransitCity.uniqueKey] 而不是 cityId：
     * 部分县级市数据源 cityId 为空，多个县会撞到同一个 key 而互相串缓存（清丰看到范县的线路）。
     */
    fun cityLines(city: TransitCity): String = "lines:${city.uniqueKey}"
}

/** 未接入缓存状态时（测试 Fake / 旧实现）共享的空状态流 */
internal val EmptyCacheFreshness: StateFlow<Map<String, CacheFreshness>> = MutableStateFlow(emptyMap())

/**
 * 没有接入新鲜度跟踪的实现（测试 Fake 等）的默认值：fromCache=false 且无时间戳，界面不显示缓存标注。
 * 只发射一个固定值，不需要协程作用域。
 */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
val NoCacheFreshness: StateFlow<CacheFreshness> = object : StateFlow<CacheFreshness> {
    override val value: CacheFreshness = CacheFreshness(fromCache = false, fetchedAtMillis = 0L)
    override val replayCache: List<CacheFreshness> get() = listOf(value)
    override suspend fun collect(collector: FlowCollector<CacheFreshness>): Nothing {
        collector.emit(value)
        awaitCancellation()
    }
}
