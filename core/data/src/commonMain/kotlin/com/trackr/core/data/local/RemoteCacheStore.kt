package com.trackr.core.data.local

import com.trackr.core.database.dao.RemoteCacheDao
import com.trackr.core.database.entity.RemoteCacheEntity
import kotlinx.coroutines.CancellationException

/**
 * 远程静态数据的分类。只放「公开、非实时、可跨会话复用」的数据：
 * 实时车辆、附近站、到站文案、时刻表预测一律不进这里。
 *
 * @property keyPrefix 分类前缀（拼缓存 key 用）
 */
enum class RemoteCacheCategory(val keyPrefix: String) {
    /** 数据源支持的城市列表 */
    CITY_LIST("cities"),

    /** 某城市的全城线路列表 */
    CITY_LINES("lines"),

    /** 线路静态元信息（预留：线路名 / 方向 / 站序等，暂未接入） */
    LINE_META("line_meta"),

    /** 天气实况 / 预报报告（彩云天气 v2.5 `CaiyunWeatherResponse` JSON，供天气页离线 SWR 兜底） */
    WEATHER_REPORT("weather_report"),

    /** 天气生活指数（彩云生活指数 v1 `CaiyunLifeIndexResponse` JSON，与报告同一抓取时间成对写入） */
    WEATHER_LIFE("weather_life"),

    /** 车辆尾号限行（`CaiyunVehicleLimitResponse` JSON） */
    VEHICLE_LIMIT("vehicle_limit");

    companion object {
        fun fromName(name: String): RemoteCacheCategory? = entries.firstOrNull { it.name == name }
    }
}

/** 磁盘缓存里的一条记录（JSON 原文 + 原始抓取墙钟时间） */
data class RemoteCacheRecord(
    val payloadJson: String,
    val fetchedAtMillis: Long
)

/** 某个分类的占用统计（缓存管理页用） */
data class RemoteCacheStat(
    val category: RemoteCacheCategory,
    val count: Int,
    val totalBytes: Long,
    val oldestFetchedAtMillis: Long
)

/**
 * 远程静态数据磁盘缓存（Room `remote_cache`，库版本 8）。
 *
 * 读写失败一律当没有缓存，不抛异常（取消照常抛）；是否过期、还能不能返回旧值由调用方决定。
 */
interface RemoteCacheStore {
    suspend fun read(key: String): RemoteCacheRecord?
    suspend fun write(key: String, category: RemoteCacheCategory, payloadJson: String, fetchedAtMillis: Long)
    suspend fun delete(key: String)
    suspend fun clearCategory(category: RemoteCacheCategory)
    suspend fun stats(): List<RemoteCacheStat>
}

/** 没有磁盘缓存（旧存储模式 / 测试） */
object NoRemoteCacheStore : RemoteCacheStore {
    override suspend fun read(key: String): RemoteCacheRecord? = null
    override suspend fun write(key: String, category: RemoteCacheCategory, payloadJson: String, fetchedAtMillis: Long) = Unit
    override suspend fun delete(key: String) = Unit
    override suspend fun clearCategory(category: RemoteCacheCategory) = Unit
    override suspend fun stats(): List<RemoteCacheStat> = emptyList()
}

/**
 * Room 实现。
 *
 * - 写入后按分类只保留最新的 [maxEntriesPerCategory] 条（按抓取时间倒序）；
 * - 每写 [PRUNE_EVERY_WRITES] 次顺带清掉超过 [maxAgeMillis] 的旧条目（沿用 [RoomLineStopsCache] 的节流思路）；
 * - [nowMillis] 为墙钟毫秒，测试可注入。
 */
class RoomRemoteCacheStore(
    private val dao: RemoteCacheDao,
    private val maxEntriesPerCategory: Int = DEFAULT_MAX_ENTRIES_PER_CATEGORY,
    private val maxAgeMillis: Long = DEFAULT_MAX_AGE_MILLIS,
    private val nowMillis: () -> Long
) : RemoteCacheStore {

    private var writesSincePrune = 0

    override suspend fun read(key: String): RemoteCacheRecord? = guardOrEmpty {
        dao.get(key)?.let { RemoteCacheRecord(it.payloadJson, it.fetchedAt) }
    }

    override suspend fun write(key: String, category: RemoteCacheCategory, payloadJson: String, fetchedAtMillis: Long) {
        guard {
            val sizeBytes = payloadJson.encodeToByteArray().size
            dao.upsert(
                RemoteCacheEntity(
                    cacheKey = key,
                    category = category.name,
                    payloadJson = payloadJson,
                    fetchedAt = fetchedAtMillis,
                    sizeBytes = sizeBytes
                )
            )
            if (maxEntriesPerCategory > 0) {
                dao.pruneCategory(category.name, maxEntriesPerCategory)
            }
            if (++writesSincePrune >= PRUNE_EVERY_WRITES) {
                writesSincePrune = 0
                dao.deleteOlderThan(nowMillis() - maxAgeMillis)
            }
        }
    }

    override suspend fun delete(key: String) {
        guard { dao.delete(key) }
    }

    override suspend fun clearCategory(category: RemoteCacheCategory) {
        guard { dao.deleteCategory(category.name) }
    }

    override suspend fun stats(): List<RemoteCacheStat> = guardOrEmpty {
        dao.statsByCategory().mapNotNull { row ->
            val category = RemoteCacheCategory.fromName(row.category) ?: return@mapNotNull null
            RemoteCacheStat(
                category = category,
                count = row.entryCount,
                totalBytes = row.totalBytes,
                oldestFetchedAtMillis = row.oldestFetchedAt
            )
        }
    } ?: emptyList()

    private inline fun guard(block: () -> Unit) {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
        }
    }

    private inline fun <T> guardOrEmpty(block: () -> T?): T? {
        return try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        /** 每个分类最多保留的条数（偶尔访问的几个城市够用，防止长期积累占空间） */
        const val DEFAULT_MAX_ENTRIES_PER_CATEGORY = 16

        /** 超过这么久没更新的条目在写入时顺带清理 */
        const val DEFAULT_MAX_AGE_MILLIS = 30L * 24 * 60 * 60 * 1000L

        /** 每写这么多次顺带清理一次过期条目 */
        const val PRUNE_EVERY_WRITES = 20
    }
}
