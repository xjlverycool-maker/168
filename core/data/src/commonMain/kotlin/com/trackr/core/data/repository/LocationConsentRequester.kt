package com.trackr.core.data.repository

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * 「第三方定位明示告知」的重新征求信号（跨层契约）。
 *
 * 系统定位权限（Android `ACCESS_FINE_LOCATION` / 「始终允许」）与应用内隐私同意
 * （`LocationPrivacyState.consent`）是两个独立门控：系统已授权并不等于用户已在应用内
 * 同意向第三方发送模糊化坐标。用户曾点「仅手动选城」拒绝告知、或告知版本过期时，
 * 设置页 / 天气页拦截自动或手动定位后通过本契约发出信号，由应用级权限引导
 * 重新弹出 `LocationConsentDialog`，避免出现「只弹提示、没有重新同意入口」的死锁。
 *
 * 实现与 UI 解耦：ViewModel 只发信号，不持有 Activity / Dialog / Composition 引用。
 */
interface LocationConsentRequester {
    val requests: Flow<Unit>

    /** 请求重新展示位置信息使用说明，由用户明确二选一 */
    fun requestConsent()
}

/**
 * 进程内单例实现：`Channel.CONFLATED` 保留最近一条未消费信号——
 * 冷启动订阅尚未建立时不丢事件，快速重复点击合并为一次弹窗，且不阻塞 ViewModel。
 */
class MutableLocationConsentRequester : LocationConsentRequester {
    private val _requests = Channel<Unit>(Channel.CONFLATED)
    override val requests: Flow<Unit> = _requests.receiveAsFlow()

    override fun requestConsent() {
        _requests.trySend(Unit)
    }
}
