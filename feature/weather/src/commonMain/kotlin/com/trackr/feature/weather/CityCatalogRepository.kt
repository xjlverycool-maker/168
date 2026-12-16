package com.trackr.feature.weather

import com.trackr.core.network.weather.CityCatalog

/** 离线城市数据来源；生产实现读取打包进来的 `files/cities.json`，测试可替换。 */
interface CityCatalogRepository {
    suspend fun get(): CityCatalog
}

/** 读一次 JSON 文本后缓存解析结果（进程内只解析一次）。读取失败不缓存，下次重试。 */
class CachedCityCatalogRepository(
    private val readJson: suspend () -> String,
) : CityCatalogRepository {
    private var cached: CityCatalog? = null

    override suspend fun get(): CityCatalog {
        cached?.let { return it }
        return CityCatalog.parse(readJson()).also { cached = it }
    }
}
