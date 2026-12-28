package com.trackr.core.designsystem.icon

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.ic_alt_route
import com.trackr.core.designsystem.resources.ic_alt_route_filled
import com.trackr.core.designsystem.resources.ic_arrow_drop_down
import com.trackr.core.designsystem.resources.ic_back
import com.trackr.core.designsystem.resources.ic_bell
import com.trackr.core.designsystem.resources.ic_calendar
import com.trackr.core.designsystem.resources.ic_check
import com.trackr.core.designsystem.resources.ic_chevron_right
import com.trackr.core.designsystem.resources.ic_clock
import com.trackr.core.designsystem.resources.ic_close
import com.trackr.core.designsystem.resources.ic_copy
import com.trackr.core.designsystem.resources.ic_delete
import com.trackr.core.designsystem.resources.ic_directions_bus
import com.trackr.core.designsystem.resources.ic_directions_bus_filled
import com.trackr.core.designsystem.resources.ic_download
import com.trackr.core.designsystem.resources.ic_drag
import com.trackr.core.designsystem.resources.ic_edit
import com.trackr.core.designsystem.resources.ic_explore_filled
import com.trackr.core.designsystem.resources.ic_explore_outlined
import com.trackr.core.designsystem.resources.ic_location_on
import com.trackr.core.designsystem.resources.ic_metro
import com.trackr.core.designsystem.resources.ic_more
import com.trackr.core.designsystem.resources.ic_my_location
import com.trackr.core.designsystem.resources.ic_navigation
import com.trackr.core.designsystem.resources.ic_open_in_new
import com.trackr.core.designsystem.resources.ic_person
import com.trackr.core.designsystem.resources.ic_person_filled
import com.trackr.core.designsystem.resources.ic_play
import com.trackr.core.designsystem.resources.ic_plus
import com.trackr.core.designsystem.resources.ic_qr_code
import com.trackr.core.designsystem.resources.ic_refresh
import com.trackr.core.designsystem.resources.ic_remove
import com.trackr.core.designsystem.resources.ic_route
import com.trackr.core.designsystem.resources.ic_search
import com.trackr.core.designsystem.resources.ic_share
import com.trackr.core.designsystem.resources.ic_star
import com.trackr.core.designsystem.resources.ic_star_filled
import com.trackr.core.designsystem.resources.ic_swap
import com.trackr.core.designsystem.resources.ic_swap_vertical
import com.trackr.core.designsystem.resources.ic_verified_user
import com.trackr.core.designsystem.resources.ic_walk
import com.trackr.core.designsystem.resources.ic_warning
import com.trackr.core.designsystem.resources.ic_car
import com.trackr.core.designsystem.resources.ic_drop
import com.trackr.core.designsystem.resources.ic_first_aid
import com.trackr.core.designsystem.resources.ic_fish
import com.trackr.core.designsystem.resources.ic_shield_warning
import com.trackr.core.designsystem.resources.ic_sneaker
import com.trackr.core.designsystem.resources.ic_suitcase
import com.trackr.core.designsystem.resources.ic_sunrise
import com.trackr.core.designsystem.resources.ic_sunset
import com.trackr.core.designsystem.resources.ic_thermometer
import com.trackr.core.designsystem.resources.ic_tshirt
import com.trackr.core.designsystem.resources.ic_weather_cloudy
import com.trackr.core.designsystem.resources.ic_weather_fog
import com.trackr.core.designsystem.resources.ic_weather_haze
import com.trackr.core.designsystem.resources.ic_weather_night
import com.trackr.core.designsystem.resources.ic_weather_partly_cloudy
import com.trackr.core.designsystem.resources.ic_weather_partly_cloudy_night
import com.trackr.core.designsystem.resources.ic_weather_rain
import com.trackr.core.designsystem.resources.ic_weather_snow
import com.trackr.core.designsystem.resources.ic_weather_storm
import com.trackr.core.designsystem.resources.ic_weather_sunny
import com.trackr.core.designsystem.resources.ic_weather_unknown
import com.trackr.core.designsystem.resources.ic_weather_wind
import org.jetbrains.compose.resources.vectorResource

/**
 * 全仓库唯一的图标入口（Compose Resources 门面）。
 *
 * 所有图标资产统一位于 `:core:designsystem` 的 `composeResources/drawable/ic_*.xml`，
 * 采用 960×960 视口、24dp 尺寸、`#000000` 填充（通用图标来自 Google Fonts Material Symbols；
 * 天气与生活指数图标来自 Phosphor Icons，MIT 协议），
 * 调用端通过 `Icon(imageVector = TrackrIcons.X, tint = MaterialTheme.colorScheme.…)` 动态着色。
 * 业务模块不得再手绘 `ImageVector` / `Path` 图标或引入 `material-icons-*` 依赖。
 */
object TrackrIcons {
    // 导航与基础操作
    val ArrowDropDown: ImageVector @Composable get() = vectorResource(Res.drawable.ic_arrow_drop_down)
    val Back: ImageVector @Composable get() = vectorResource(Res.drawable.ic_back)
    val ChevronRight: ImageVector @Composable get() = vectorResource(Res.drawable.ic_chevron_right)
    val Close: ImageVector @Composable get() = vectorResource(Res.drawable.ic_close)
    val More: ImageVector @Composable get() = vectorResource(Res.drawable.ic_more)
    val Navigation: ImageVector @Composable get() = vectorResource(Res.drawable.ic_navigation)
    val Refresh: ImageVector @Composable get() = vectorResource(Res.drawable.ic_refresh)

    // 状态与通用操作
    val Bell: ImageVector @Composable get() = vectorResource(Res.drawable.ic_bell)
    val Calendar: ImageVector @Composable get() = vectorResource(Res.drawable.ic_calendar)
    val Check: ImageVector @Composable get() = vectorResource(Res.drawable.ic_check)
    val Clock: ImageVector @Composable get() = vectorResource(Res.drawable.ic_clock)
    val Copy: ImageVector @Composable get() = vectorResource(Res.drawable.ic_copy)
    val Delete: ImageVector @Composable get() = vectorResource(Res.drawable.ic_delete)
    val Download: ImageVector @Composable get() = vectorResource(Res.drawable.ic_download)
    val Drag: ImageVector @Composable get() = vectorResource(Res.drawable.ic_drag)
    val Edit: ImageVector @Composable get() = vectorResource(Res.drawable.ic_edit)
    val OpenInNew: ImageVector @Composable get() = vectorResource(Res.drawable.ic_open_in_new)
    val Play: ImageVector @Composable get() = vectorResource(Res.drawable.ic_play)
    val Plus: ImageVector @Composable get() = vectorResource(Res.drawable.ic_plus)
    val Qr: ImageVector @Composable get() = vectorResource(Res.drawable.ic_qr_code)
    val Remove: ImageVector @Composable get() = vectorResource(Res.drawable.ic_remove)
    val Search: ImageVector @Composable get() = vectorResource(Res.drawable.ic_search)
    val Share: ImageVector @Composable get() = vectorResource(Res.drawable.ic_share)
    val Star: ImageVector @Composable get() = vectorResource(Res.drawable.ic_star)
    val StarFilled: ImageVector @Composable get() = vectorResource(Res.drawable.ic_star_filled)
    val Swap: ImageVector @Composable get() = vectorResource(Res.drawable.ic_swap)
    val SwapVertical: ImageVector @Composable get() = vectorResource(Res.drawable.ic_swap_vertical)
    val VerifiedUser: ImageVector @Composable get() = vectorResource(Res.drawable.ic_verified_user)
    val Warning: ImageVector @Composable get() = vectorResource(Res.drawable.ic_warning)

    // 出行与地点
    val AltRoute: ImageVector @Composable get() = vectorResource(Res.drawable.ic_alt_route)
    val AltRouteFilled: ImageVector @Composable get() = vectorResource(Res.drawable.ic_alt_route_filled)
    val DirectionsBus: ImageVector @Composable get() = vectorResource(Res.drawable.ic_directions_bus)
    val DirectionsBusFilled: ImageVector @Composable get() = vectorResource(Res.drawable.ic_directions_bus_filled)
    val ExploreFilled: ImageVector @Composable get() = vectorResource(Res.drawable.ic_explore_filled)
    val ExploreOutlined: ImageVector @Composable get() = vectorResource(Res.drawable.ic_explore_outlined)
    val LocationOn: ImageVector @Composable get() = vectorResource(Res.drawable.ic_location_on)
    val Metro: ImageVector @Composable get() = vectorResource(Res.drawable.ic_metro)
    val MyLocation: ImageVector @Composable get() = vectorResource(Res.drawable.ic_my_location)
    val Person: ImageVector @Composable get() = vectorResource(Res.drawable.ic_person)
    val PersonFilled: ImageVector @Composable get() = vectorResource(Res.drawable.ic_person_filled)
    val Route: ImageVector @Composable get() = vectorResource(Res.drawable.ic_route)
    val Walk: ImageVector @Composable get() = vectorResource(Res.drawable.ic_walk)

    // 天气（和风 skycon 映射）
    val WeatherCloudy: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_cloudy)
    val WeatherFog: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_fog)
    val WeatherHaze: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_haze)
    val WeatherNight: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_night)
    val WeatherPartlyCloudy: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_partly_cloudy)
    val WeatherPartlyCloudyNight: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_partly_cloudy_night)
    val WeatherRain: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_rain)
    val WeatherSnow: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_snow)
    val WeatherStorm: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_storm)
    val WeatherSunny: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_sunny)
    val WeatherUnknown: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_unknown)
    val WeatherWind: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_wind)

    // 气象与生活指数（Phosphor Icons，MIT）：全部走矢量，禁止再用 emoji 充当图标
    val Sunrise: ImageVector @Composable get() = vectorResource(Res.drawable.ic_sunrise)
    val Sunset: ImageVector @Composable get() = vectorResource(Res.drawable.ic_sunset)
    val Thermometer: ImageVector @Composable get() = vectorResource(Res.drawable.ic_thermometer)
    val Car: ImageVector @Composable get() = vectorResource(Res.drawable.ic_car)
    val Drop: ImageVector @Composable get() = vectorResource(Res.drawable.ic_drop)

    // 8 项生活指数 + 未知字段兜底
    val LifeSport: ImageVector @Composable get() = vectorResource(Res.drawable.ic_sneaker)
    val LifeRoad: ImageVector @Composable get() = vectorResource(Res.drawable.ic_car)
    val LifeUltraviolet: ImageVector @Composable get() = vectorResource(Res.drawable.ic_weather_sunny)
    val LifeDressing: ImageVector @Composable get() = vectorResource(Res.drawable.ic_tshirt)
    val LifeColdRisk: ImageVector @Composable get() = vectorResource(Res.drawable.ic_first_aid)
    val LifeTravel: ImageVector @Composable get() = vectorResource(Res.drawable.ic_suitcase)
    val LifeAngling: ImageVector @Composable get() = vectorResource(Res.drawable.ic_fish)
    val LifeCarWashing: ImageVector @Composable get() = vectorResource(Res.drawable.ic_drop)
    val LifeGeneric: ImageVector @Composable get() = vectorResource(Res.drawable.ic_shield_warning)
}
