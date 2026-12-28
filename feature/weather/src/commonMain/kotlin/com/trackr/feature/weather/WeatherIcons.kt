@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalResourceApi::class,
)

package com.trackr.feature.weather

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.feature.weather.resources.Res
import io.github.alexzhirkevich.compottie.Compottie
import io.github.alexzhirkevich.compottie.LottieCompositionSpec
import io.github.alexzhirkevich.compottie.rememberLottieComposition
import io.github.alexzhirkevich.compottie.rememberLottiePainter
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.ExperimentalResourceApi

/**
 * 顶部头图 Lottie 动效总开关。默认开启；
 * Compose UI 测试可通过 `CompositionLocalProvider(LocalWeatherHeroAnimationEnabled provides false)`
 * 降级为静态矢量，避免无限循环动画阻塞 `waitForIdle`。
 */
internal val LocalWeatherHeroAnimationEnabled = compositionLocalOf { true }

/**
 * 天空状况 code → `TrackrIcons` 矢量图标（Phosphor Icons, MIT）。
 * 未知 code 统一回退到 [TrackrIcons.WeatherUnknown]，全链路不再出现任何 emoji 图标。
 *
 * 列表 / 时间轴等静态位置直接使用本映射；顶部头图走 [AnimatedWeatherHeroIcon]（Lottie），
 * 其降级路径同样回退到这里的静态矢量图标。
 */
@Composable
internal fun weatherSkyconIcon(code: String): ImageVector = when (code) {
    "CLEAR_DAY" -> TrackrIcons.WeatherSunny
    "CLEAR_NIGHT" -> TrackrIcons.WeatherNight
    "PARTLY_CLOUDY_DAY" -> TrackrIcons.WeatherPartlyCloudy
    "PARTLY_CLOUDY_NIGHT" -> TrackrIcons.WeatherPartlyCloudyNight
    "CLOUDY" -> TrackrIcons.WeatherCloudy
    "LIGHT_HAZE", "MODERATE_HAZE", "HEAVY_HAZE" -> TrackrIcons.WeatherHaze
    "FOG" -> TrackrIcons.WeatherFog
    "LIGHT_RAIN", "MODERATE_RAIN", "HEAVY_RAIN" -> TrackrIcons.WeatherRain
    "STORM_RAIN" -> TrackrIcons.WeatherStorm
    "LIGHT_SNOW", "MODERATE_SNOW", "HEAVY_SNOW", "STORM_SNOW" -> TrackrIcons.WeatherSnow
    "DUST", "SAND", "WIND" -> TrackrIcons.WeatherWind
    else -> TrackrIcons.WeatherUnknown
}

/**
 * 天空状况 code → 内置 Meteocons（MIT）`fill` 风格 Lottie 资源文件名（位于 `files/weather_lottie/`）。
 * 映射与彩云全量 `skycon` 对齐，未知 code 统一回退到 `not-available.json`。
 */
internal fun weatherLottieAssetName(skyconCode: String): String = when (skyconCode) {
    "CLEAR_DAY" -> "clear-day.json"
    "CLEAR_NIGHT" -> "clear-night.json"
    "PARTLY_CLOUDY_DAY" -> "partly-cloudy-day.json"
    "PARTLY_CLOUDY_NIGHT" -> "partly-cloudy-night.json"
    "CLOUDY" -> "overcast.json"
    "LIGHT_HAZE", "MODERATE_HAZE", "HEAVY_HAZE" -> "haze-day.json"
    "LIGHT_RAIN", "MODERATE_RAIN" -> "rain.json"
    "HEAVY_RAIN", "STORM_RAIN" -> "thunderstorms-rain.json"
    "FOG" -> "fog.json"
    "LIGHT_SNOW", "MODERATE_SNOW", "HEAVY_SNOW", "STORM_SNOW" -> "snow.json"
    "DUST", "SAND", "WIND" -> "wind.json"
    else -> "not-available.json"
}

/** 天空状况矢量图标（带无障碍描述）。列表、时间轴、三日/逐日预报继续使用静态矢量。 */
@Composable
internal fun WeatherSkyconIcon(
    skyconCode: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    Icon(
        imageVector = weatherSkyconIcon(skyconCode),
        contentDescription = contentDescription,
        modifier = modifier.size(size),
    )
}

/**
 * 顶部头图天气图标：离线内置的 Meteocons `fill` 风格 Lottie 彩色无限循环动画。
 *
 * 三重安全降级（任一命中都无感回退到原有 [TrackrIcons] 静态天气矢量图标）：
 * 1. 系统无障碍「减弱动画」开启（Android `ANIMATOR_DURATION_SCALE == 0f` / iOS Reduce Motion）；
 * 2. [enableAnimation] 为 `false` 或 [LocalWeatherHeroAnimationEnabled] 关闭（测试环境默认关闭）；
 * 3. Lottie JSON 资源读取失败或解析异常（`isFailure`）。
 *
 * 资源只从打包的 `files/weather_lottie/` 下的 JSON 读取，不发起任何运行时网络请求。
 */
@Composable
internal fun AnimatedWeatherHeroIcon(
    skyconCode: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enableAnimation: Boolean = true,
) {
    val animationAllowed = enableAnimation &&
        LocalWeatherHeroAnimationEnabled.current &&
        !rememberReducedMotionEnabled()
    if (!animationAllowed) {
        StaticWeatherHeroGlyph(skyconCode, contentDescription, modifier)
        return
    }

    val assetName = weatherLottieAssetName(skyconCode)
    val json by produceState<String?>(initialValue = null, key1 = assetName) {
        value = try {
            Res.readBytes("files/weather_lottie/$assetName").decodeToString()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            // 读取失败：保持 null，渲染静态矢量
            null
        }
    }
    val jsonText = json
    if (jsonText == null) {
        // 读取中 / 读取失败：先展示静态矢量，避免空白闪烁
        StaticWeatherHeroGlyph(skyconCode, contentDescription, modifier)
        return
    }

    // remember(spec)：JsonString 实例不覆写 equals，必须按 JSON 文本记忆，
    // 否则每次重组都会重新解析，解析失败时还会陷入「失败 → 重组 → 再解析」循环。
    val spec = remember(jsonText) { LottieCompositionSpec.JsonString(jsonText) }
    val compositionResult = rememberLottieComposition(spec)
    val composition = compositionResult.value
    if (composition == null || compositionResult.isFailure) {
        // 解析中保持静态矢量；解析异常（isFailure）同样回退静态图标
        StaticWeatherHeroGlyph(skyconCode, contentDescription, modifier)
        return
    }

    val painter = rememberLottiePainter(
        composition = composition,
        iterations = Compottie.IterateForever,
    )
    Image(
        painter = painter,
        contentDescription = contentDescription,
        modifier = modifier.testTag("weather_hero_lottie"),
        contentScale = ContentScale.Fit,
    )
}

/** 头图静态降级图标：复用 `:core:designsystem` 的 `TrackrIcons.Weather*` 静态矢量。 */
@Composable
private fun StaticWeatherHeroGlyph(
    skyconCode: String,
    contentDescription: String?,
    modifier: Modifier,
) {
    Icon(
        imageVector = weatherSkyconIcon(skyconCode),
        contentDescription = contentDescription,
        tint = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.testTag("weather_hero_static_icon"),
    )
}

/** 8 项生活指数 field → `TrackrIcons` 矢量图标；未知字段回退到 [TrackrIcons.LifeGeneric]。 */
@Composable
internal fun lifeIndexIcon(field: String): ImageVector = when (field) {
    "SportIndex" -> TrackrIcons.LifeSport
    "RoadConditionIndex" -> TrackrIcons.LifeRoad
    "UltravioletIndex" -> TrackrIcons.LifeUltraviolet
    "DressingIndex" -> TrackrIcons.LifeDressing
    "ColdRiskIndex" -> TrackrIcons.LifeColdRisk
    "TravelIndex" -> TrackrIcons.LifeTravel
    "AnglingIndex" -> TrackrIcons.LifeAngling
    "CarWashingIndex" -> TrackrIcons.LifeCarWashing
    else -> TrackrIcons.LifeGeneric
}
