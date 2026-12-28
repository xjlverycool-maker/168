package com.trackr

import android.app.Application
import android.util.Log
import com.trackr.core.data.repository.CityRepository
import com.trackr.core.data.repository.DefaultFavoritesRepository
import com.trackr.core.domain.platform.MapSdkInitializer
import com.trackr.data.local.StorageBackend
import com.trackr.data.remote.amap.AmapSdkKeySync
import com.trackr.data.repository.ITransitRepository
import com.trackr.di.AppScopeQualifier
import com.trackr.di.appModules
import com.trackr.platform.device.DeviceCompatCenter
import com.trackr.widget.FavoritesShortcutWidgetSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.android.ext.android.get
import org.koin.android.ext.android.getKoin
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin

class TrackrApp : Application() {

    /** 启动后台预热协程；Robolectric 用例结束时先等它收尾再关闭 Koin，避免它在 Koin 关闭后又打开资源 */
    private var preheatJob: Job? = null

    override fun onCreate() {
        super.onCreate()

        // 网络客户端、数据源、存储和仓库由 Koin 懒构建。startKoin 只登记定义，不触发磁盘 I/O
        startKoinOnce()

        // 纯内存记录构建时 Key，不触碰高德 SDK；隐私说明同意后按需初始化。
        get<MapSdkInitializer>().configureBuiltInKeys(BuildConfig.AMAP_ANDROID_KEY, BuildConfig.AMAP_WEB_KEY)

        // 避免在 Application.onCreate 主线程串行 runBlocking 读盘：
        // 在后台 IO 线程池并行预热存储与核心仓库，与 MainActivity / DecorView / Compose 创建重叠执行；
        // 定时提醒仓库（IScheduledReminderRepository）与路线分组包装器改为首次使用时按需加载。
        val koin = getKoin()
        preheatJob = koin.get<CoroutineScope>(AppScopeQualifier).launch(Dispatchers.IO) {
            try {
                // 设备兼容框架预热：首次识别厂商系统可能触发系统属性读取，放在 IO 线程避免卡主线程
                DeviceCompatCenter.warmUp(this@TrackrApp)
                val storage = koin.get<StorageBackend>()
                if (storage.amapKeys.privacyConsent.value == true) {
                    runCatching { koin.get<MapSdkInitializer>().initialize(storage.amapKeys.androidKey.value) }.let { }
                }
                koin.get<AmapSdkKeySync>().start()
                // 并发预读设置/搜索历史与收藏 7 张表，随后初始化核心仓库直接命中内存缓存
                storage.preloadCoreStores()
                koin.get<DefaultFavoritesRepository>()
                koin.get<ITransitRepository>()
                // 收藏真变了才同步桌面快捷方式和小组件
                koin.get<FavoritesShortcutWidgetSync>().start()
                // 城市数据自动更新中心：恢复持久化设置 / 生效版本，并按需在前台到期补齐一次
                // （后台周期同步由 WorkManager 唯一周期任务负责，互斥锁保证不会并发写入）
                val cityRepository = koin.get<CityRepository>()
                cityRepository.ensureLoaded()
                cityRepository.checkCatchUp()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.w(TAG, "启动后台预热异常（将由首次访问按需加载兜底）", e)
            }
        }
    }

    /**
     * 进程终止（真机不会回调，Robolectric 每个用例结束时会调用）：主动关闭 Koin 中带 onClose 的单例，
     * 停掉 Room 库 / DataStore 作用域 / AppScope，避免上一个用例的 Room InvalidationTracker 等后台协程
     * 在 Robolectric 重置 SQLite 影子连接后继续运行，把未捕获异常漏给下一个用例。
     */
    override fun onTerminate() {
        preheatJob?.cancel()
        if (GlobalContext.getOrNull() != null) {
            // 先等预热协程退出（取消会在下一个挂起点生效），再关闭 Koin：
            // 否则它可能在 stopKoin 之后才打开 Room 库，留着 InvalidationTracker 在下一个用例里抛错
            runBlocking { withTimeoutOrNull(5_000L) { preheatJob?.join() } }
            runCatching { stopKoin() }.onFailure { Log.w(TAG, "用例结束关闭 Koin 失败", it) }
        }
        preheatJob = null
        super.onTerminate()
    }

    private fun startKoinOnce() {
        // 生产环境每个进程只会走一次；Robolectric 每个用例都新建 Application，而 Koin 的全局容器跨用例保留，先停掉旧的
        if (GlobalContext.getOrNull() != null) stopKoin()
        startKoin {
            androidContext(this@TrackrApp)
            modules(appModules)
        }
    }

    private companion object {
        const val TAG = "TrackrApp"
    }
}
