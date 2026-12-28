package com.trackr.feature.bus.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.trackr.core.data.repository.CacheFreshness
import com.trackr.feature.bus.resources.Res as BusRes
import com.trackr.feature.bus.resources.bus_cache_ago_days
import com.trackr.feature.bus.resources.bus_cache_ago_hours
import com.trackr.feature.bus.resources.bus_cache_ago_just_now
import com.trackr.feature.bus.resources.bus_cache_ago_minutes
import com.trackr.feature.bus.resources.bus_cache_note_offline
import kotlin.time.Clock
import org.jetbrains.compose.resources.stringResource

/** 缓存数据距今多久（纯计算，方便单测） */
internal sealed interface CacheAge {
    data object JustNow : CacheAge
    data class Minutes(val count: Int) : CacheAge
    data class Hours(val count: Int) : CacheAge
    data class Days(val count: Int) : CacheAge
}

internal fun cacheAgeOf(fetchedAtMillis: Long, nowMillis: Long): CacheAge {
    // 时钟回拨 / 抓取时间在未来：按「刚刚」处理，不显示负数
    val minutes = (nowMillis - fetchedAtMillis).coerceAtLeast(0L) / 60_000L
    return when {
        minutes < 1L -> CacheAge.JustNow
        minutes < 60L -> CacheAge.Minutes(minutes.toInt())
        minutes < 24L * 60L -> CacheAge.Hours((minutes / 60L).toInt())
        else -> CacheAge.Days((minutes / (24L * 60L)).toInt())
    }
}

/**
 * 数据来自离线缓存（磁盘种子 / 内存旧值）时的提示文案：「离线缓存 · 更新于 X 前」。
 *
 * [freshness] 为 null、不是缓存旧值（fromCache=false）或时间戳无效时返回 null（不显示）。
 * 时间按首次组合时的墙钟计算，同一份缓存（时间戳不变）不重复取时钟。
 */
@Composable
internal fun offlineCacheNote(freshness: CacheFreshness?): String? {
    val cached = freshness?.takeIf { it.fromCache && it.fetchedAtMillis > 0L } ?: return null
    val now = remember(cached.fetchedAtMillis) { Clock.System.now().toEpochMilliseconds() }
    val ageText = when (val age = cacheAgeOf(cached.fetchedAtMillis, now)) {
        CacheAge.JustNow -> stringResource(BusRes.string.bus_cache_ago_just_now)
        is CacheAge.Minutes -> stringResource(BusRes.string.bus_cache_ago_minutes, age.count)
        is CacheAge.Hours -> stringResource(BusRes.string.bus_cache_ago_hours, age.count)
        is CacheAge.Days -> stringResource(BusRes.string.bus_cache_ago_days, age.count)
    }
    return stringResource(BusRes.string.bus_cache_note_offline, ageText)
}
