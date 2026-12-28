package com.trackr.core.model

/**
 * 路线规划的出发时间选项。
 *
 * - [Now]：现在出发，走实时/当前时刻算路；
 * - [Scheduled]：预约出发（epoch 毫秒），支持今天 / 明天 / 未来 7 天内指定时刻。
 *
 * 只含不可变基本类型，满足 Compose 稳定性（见根目录 `compose_stability.conf`）。
 */
sealed interface DepartureTimeOption {
    /** 现在出发 */
    data object Now : DepartureTimeOption

    /** 预约出发，[epochMillis] 为 UTC 毫秒时间戳 */
    data class Scheduled(val epochMillis: Long) : DepartureTimeOption

    val isScheduled: Boolean
        get() = this is Scheduled
}
