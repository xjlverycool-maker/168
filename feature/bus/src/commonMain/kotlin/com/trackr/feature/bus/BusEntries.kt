package com.trackr.feature.bus

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import coil3.ImageLoader
import com.trackr.core.data.repository.DefaultNoticeArticleRepository
import com.trackr.core.data.repository.NoticeArticleRepository
import com.trackr.core.domain.platform.MonotonicClock
import com.trackr.core.navigation.TrackrNavigator
import com.trackr.core.navigation.ScreenKey
import com.trackr.core.data.repository.SettingsRepository
import com.trackr.core.network.notice.NoticeArticleLoader
import com.trackr.feature.bus.elder.ArrivalAlertViewModel
import com.trackr.feature.bus.elder.ElderBusHomeScreen
import com.trackr.feature.bus.home.BusHomeRoute
import com.trackr.feature.bus.home.BusHomeViewModel
import com.trackr.feature.bus.notice.NoticeDetailScreen
import com.trackr.feature.bus.notice.NoticeDetailViewModel
import com.trackr.feature.bus.notice.NoticeListScreen
import com.trackr.feature.bus.notice.PlatformShareHandler
import com.trackr.feature.bus.notice.busPlatformModule
import com.trackr.ui.navigation.LocalAppViewModelStoreOwner
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module

/**
 * 公交首页（公交页签根页）的导航入口（`:composeApp` 组装）。第 19 步起页面在 commonMain，Android / iOS 共用。
 */
fun EntryProviderScope<NavKey>.busEntries(navigator: TrackrNavigator) {
    entry<ScreenKey.Home> {
        // Activity 级的首页 ViewModel（权限回调、TrackrRoot 首帧关轮询也用它），和原来一样
        val viewModel: BusHomeViewModel = koinViewModel(viewModelStoreOwner = LocalAppViewModelStoreOwner.current)
        BusHomeRoute(viewModel = viewModel, navigator = navigator)
    }

    // 公告列表：数据直接读首页那个 Activity 级 ViewModel 已经拉好的 notices，
    // 不再发一次请求，也保证「顶栏入口」和「首页横幅」看到的是同一批公告。
    entry<ScreenKey.NoticeList> {
        val viewModel: BusHomeViewModel = koinViewModel(viewModelStoreOwner = LocalAppViewModelStoreOwner.current)
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        NoticeListScreen(
            cityName = state.currentCity.cityName,
            notices = state.notices,
            onBack = { navigator.popChildPage() },
            onOpenNotice = { notice ->
                navigator.open(
                    ScreenKey.NoticeDetail(
                        url = notice.link,
                        fallbackTitle = notice.title,
                        fallbackTime = notice.timeText
                    )
                )
            }
        )
    }

    // 公告正文：url 作为 Koin 参数，同一篇的返回栈恢复后仍会命中同一次加载
    entry<ScreenKey.NoticeDetail> { key ->
        val viewModel: NoticeDetailViewModel = koinViewModel { parametersOf(key.url) }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        // 图片与分享都是「进程级单例」：ImageLoader 复用 HttpClient 与内存缓存，
        // 分享 handler 无状态，页面切来切去不该重建
        val imageLoader: ImageLoader = koinInject()
        val shareHandler: PlatformShareHandler = koinInject()
        NoticeDetailScreen(
            state = state,
            fallbackTitle = key.fallbackTitle,
            fallbackTime = key.fallbackTime,
            imageLoader = imageLoader,
            shareHandler = shareHandler,
            onBack = { navigator.popChildPage() },
            onRetry = viewModel::retry
        )
    }
}

/**
 * 长辈版首页（§8.4、8.5，第 32 步）：同一个 Key、同一个 Activity 级 ViewModel，只换成 [ElderBusHomeScreen]。
 * 右上角「设置」进「我的」（长辈版没有底部页签）。
 */
fun EntryProviderScope<NavKey>.elderBusEntries(navigator: TrackrNavigator) {
    entry<ScreenKey.Home> {
        val viewModel: BusHomeViewModel = koinViewModel(viewModelStoreOwner = LocalAppViewModelStoreOwner.current)
        BusHomeRoute(viewModel = viewModel, navigator = navigator) { state, onEvent ->
            ElderBusHomeScreen(state = state, onEvent = onEvent, sideEffects = viewModel.sideEffects)
        }
    }
}

/** 首页的 Koin 定义；仍取 Activity 级的一个实例 */
val busModule = module {
    viewModel {
        // 补刷判断用的单调时钟：原来直接读 SystemClock.elapsedRealtime()，Android 上注入的就是它
        val clock = get<MonotonicClock>()
        BusHomeViewModel(
            settings = get(),
            favorites = get(),
            realtime = get(),
            userLocationStore = get(),
            locationRepository = get(),
            trackingController = get(),
            trackingRepository = get(),
            transitCodeLauncher = get(),
            systemSettings = get(),
            elapsedRealtimeMillis = { clock.elapsedMillis() },
            homeCoordinates = get(),
            announcer = get(),
            cityRepository = get(),
            locationPrivacy = get()
        )
    }
    // 长辈版到站整屏提醒（第 34 步），长辈导航最上层取一个
    viewModel {
        ArrivalAlertViewModel(
            trackingRepository = get(),
            trackingController = get(),
            settings = get(),
            transitCodeLauncher = get()
        )
    }

    // 公告正文：HttpClient 由 :androidApp 的 AppModule 提供（createTrackrHttpClient）。
    // 加载器自带 10 分钟 TTL + 同 URL 请求合并，所以这里保持单例，不要每个页面 new 一个。
    single {
        val settings: SettingsRepository = get()
        NoticeArticleLoader(
            httpClient = get(),
            approvedHosts = { settings.customSource.value.approvedHosts },
        )
    }
    single<NoticeArticleRepository> { DefaultNoticeArticleRepository(get()) }
    viewModel { (url: String) -> NoticeDetailViewModel(url = url, repository = get()) }

    // 平台能力（分享 handler、Coil ImageLoader）：Android 需要 Context，iOS 不需要，
    // 所以由各端 actual 的 busPlatformModule 提供，这里只把它并进来
    includes(busPlatformModule)
}
