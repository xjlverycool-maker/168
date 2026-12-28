package com.trackr.core.data.repository

import com.trackr.core.network.weather.CityCatalog

/**
 * 494 城离线目录的数据来源（原在 :feature:weather，现下沉到 :core:data 供「发现」等页面共用）。
 * 生产实现读取打包资源 `files/cities.json`，测试可替换；读取失败不缓存，下次重试。
 */
interface CityCatalogRepository {
    suspend fun get(): CityCatalog
}

/** 读一次 JSON 文本后缓存解析结果（进程内只解析一次）。 */
class CachedCityCatalogRepository(
    private val readJson: suspend () -> String,
) : CityCatalogRepository {
    private var cached: CityCatalog? = null

    override suspend fun get(): CityCatalog {
        cached?.let { return it }
        return CityCatalog.parse(readJson()).also { cached = it }
    }
}
