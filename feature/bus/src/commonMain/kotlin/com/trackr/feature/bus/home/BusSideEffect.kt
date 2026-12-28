package com.trackr.feature.bus.home

/**
 * 公交页一次性 UI 副作用（UDF：ViewModel 不持有 SnackbarHostState / Context，
 * 由页面在 LaunchedEffect 里消费）。与 [BusHomeUiState.userMessages] 不同，
 * 这类事件只属于当前页面实例，不写进状态、不重放。
 */
sealed interface BusSideEffect {

    /** 用户实际切换到了另一个城市；同城重复选择不会发这条 */
    data class CitySwitched(val cityName: String) : BusSideEffect
}
