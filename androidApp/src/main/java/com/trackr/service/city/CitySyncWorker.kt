package com.trackr.service.city

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.trackr.core.data.city.CitySyncScheduler
import com.trackr.core.data.city.normalizeCitySyncInterval
import com.trackr.core.data.repository.CityRepository
import com.trackr.core.model.CitySyncTrigger
import kotlinx.coroutines.CancellationException
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import java.util.concurrent.TimeUnit

/**
 * 城市数据定时同步（Android WorkManager 唯一周期任务的最小周期是 15 分钟）。
 *
 * 失败（网络 / HTTP / 超时 / 校验不通过）已由 [CityRepository] 记录并保留当前生效数据和旧快照，
 * 这里统一返回 success，避免 WorkManager 立即重试造成刷屏请求；下一个周期再试。
 */
class CityDataSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params), KoinComponent {

    override suspend fun doWork(): Result {
        return try {
            val repository = get<CityRepository>()
            repository.ensureLoaded()
            repository.syncNow(CitySyncTrigger.SCHEDULED)
            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            Result.success()
        }
    }

    companion object {
        /** 唯一周期任务名：开关 / 间隔变化都更新或取消这一个任务 */
        const val PERIODIC_WORK = "city_data_sync_periodic"
    }
}

/**
 * Android 平台周期调度：用 WorkManager 的唯一周期任务执行城市数据同步。
 * 自动开关关闭时取消任务；开启或间隔变化时用 UPDATE 更新周期（最短 15 分钟）。
 */
class AndroidCitySyncScheduler(private val context: Context) : CitySyncScheduler {
    override fun apply(autoSyncEnabled: Boolean, intervalMinutes: Int) {
        runCatching {
            val workManager = WorkManager.getInstance(context)
            if (!autoSyncEnabled) {
                workManager.cancelUniqueWork(CityDataSyncWorker.PERIODIC_WORK)
                return@runCatching
            }
            val minutes = normalizeCitySyncInterval(intervalMinutes).toLong()
            val request = PeriodicWorkRequestBuilder<CityDataSyncWorker>(minutes, TimeUnit.MINUTES).build()
            workManager.enqueueUniquePeriodicWork(
                CityDataSyncWorker.PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }.let { }
    }
}
