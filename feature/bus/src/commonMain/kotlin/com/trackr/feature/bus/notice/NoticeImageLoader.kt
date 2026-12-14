/*
 * 公告图片的 ImageLoader 装配（Coil 3 多平台）。
 *
 * 为什么最终引入 Coil，而不是继续用「HttpClient 取字节 + decodeToImageBitmap」：
 * 1. 西安 23 路那篇公告有 5 张可见图（3 张线路图 + 头图 + 尾部 GIF），单张线路图 514 KB、
 *    GIF 1.38 MB。主线程逐张解码会明显掉帧，自己写 LRU + 单飞 + 调度等于重写一遍图片库。
 * 2. 尾部引导图是 GIF：Compose 的 `decodeToImageBitmap()` 只出首帧，要播动图必须接
 *    Android 的 `AnimatedImageDecoder` / `GifDecoder`，这正是 coil-gif 做的。
 * 3. Coil 自带内存 LRU、同 URL 请求合并、生命周期感知，且能直接复用车来了请求用的
 *    Ktor `HttpClient`（连接池、UA、代理配置一致），不会多一套网络栈。
 *
 * 内存预算按「张」换算成字节：单张线路图解码后约 3–4 MB，8 张 ≈ 32 MB。
 * Coil 的 MemoryCache 只按字节计量，所以这里写 32 MB 并注明等价张数。
 */
package com.trackr.feature.bus.notice

import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.memory.MemoryCache
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import io.ktor.client.HttpClient

/**
 * 8 张线路图 ≈ 32 MB。
 *
 * 不设磁盘缓存：公告图片地址带 hash，内容不会变，但同一篇公告被点开的频率很低，
 * 磁盘缓存命中率不足以抵消「用户以为删了缓存其实没删」的隐私成本。
 */
private const val NOTICE_IMAGE_MEMORY_BYTES = 32L * 1024 * 1024

/**
 * 平台专属图片解码器。
 *
 * 只有 Android 需要显式注册 GIF 解码器；iOS 底层是 Skia，Codec 自己处理多帧。
 */
expect fun ComponentRegistry.Builder.addPlatformImageDecoders()

/**
 * 构建公告用的 ImageLoader：复用调用方的 Ktor [httpClient]，挂上平台解码器与内存上限。
 *
 * 每个平台在自己的 Koin 模块里调一次（Android 传 `androidContext()`，iOS 传 `PlatformContext.INSTANCE`），
 * 这样 commonMain 不需要知道 `PlatformContext` 在两端分别是什么。
 */
fun buildNoticeImageLoader(platformContext: PlatformContext, httpClient: HttpClient): ImageLoader =
    ImageLoader.Builder(platformContext)
        .components {
            add(KtorNetworkFetcherFactory(httpClient = { httpClient }))
            addPlatformImageDecoders()
        }
        .memoryCache {
            MemoryCache.Builder()
                .maxSizeBytes(NOTICE_IMAGE_MEMORY_BYTES)
                .build()
        }
        .crossfade(true)
        .build()
