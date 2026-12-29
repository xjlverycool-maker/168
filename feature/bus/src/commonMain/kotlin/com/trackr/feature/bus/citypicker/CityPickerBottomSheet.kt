package com.trackr.feature.bus.citypicker

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.component.DataSourceBadge
import com.trackr.core.designsystem.component.TrackrBottomSheet
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.action_close
import com.trackr.core.designsystem.resources.action_relocate
import com.trackr.core.designsystem.resources.ic_close
import com.trackr.core.designsystem.resources.ic_my_location
import com.trackr.core.designsystem.resources.ic_search
import com.trackr.core.domain.search.CitySearchMatcher
import com.trackr.core.model.ProvinceCityCatalog
import com.trackr.core.model.TransitCity
import com.trackr.feature.bus.resources.Res as BusRes
import com.trackr.feature.bus.resources.bus_city_clear
import com.trackr.feature.bus.resources.bus_city_current
import com.trackr.feature.bus.resources.bus_city_located
import com.trackr.feature.bus.resources.bus_city_located_name
import com.trackr.feature.bus.resources.bus_city_match_count
import com.trackr.feature.bus.resources.bus_city_province_count
import com.trackr.feature.bus.resources.bus_city_search
import com.trackr.feature.bus.resources.bus_city_search_hint
import com.trackr.feature.bus.resources.bus_city_selected_name
import com.trackr.feature.bus.resources.bus_city_subtitle
import com.trackr.feature.bus.resources.bus_city_title
import com.trackr.ui.animation.LocalAnimationEnabled
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

/**
 * 城市项条目卡片 (统一用于搜索过滤列表与省份展开列表，消除近 100 行重复渲染逻辑)
 */
@Composable
fun CityPickerItemRow(
    city: TransitCity,
    isCurrent: Boolean,
    isLocated: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showProvinceBadge: Boolean = false,
    provinceName: String? = null,
    /** 县级城市挂在所属地级市下面，缩进一级 */
    isCounty: Boolean = false,
    /** 该城市的数据源当前连不上（标记为离线） */
    isUnreachable: Boolean = false,
    shape: Shape = RoundedCornerShape(10.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = if (isCounty) 14.dp else 0.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        color = if (isCurrent) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
        },
        shape = shape
    ) {
        // 城市名在前、标签在后；放不下一行时整组标签换到下一行，标签多了自己再换行。
        // 以前标签行不占权重、先量，大字体下把城市名挤成一字一行（#44）。
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 8.dp)
            ) {
                Text(
                    text = city.cityName,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                if (showProvinceBadge) {
                    val prov = provinceName ?: city.province.ifBlank {
                        ProvinceCityCatalog.inferProvince(city.cityName)
                    }
                    val trail = city.prefectureTrail()
                    if (prov.isNotBlank() || trail.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = listOf(prov, trail).filter { it.isNotBlank() }.joinToString(" · "),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                if (isCurrent) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            text = stringResource(BusRes.string.bus_city_current),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
                if (isLocated) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = stringResource(BusRes.string.bus_city_located),
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
                if (isUnreachable) {
                    // 数据源声明支持城市在线探测、且这个城市此刻连不上
                    DataSourceBadge(
                        text = "离线",
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = MaterialTheme.shapes.extraSmall,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

/**
 * 「省 → 地级市 → 县级市」里的地级市分组标题（上级城市本身不在列表时用）
 */
@Composable
private fun PrefectureHeaderRow(name: String, province: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (province.isNotBlank()) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = province,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * 热门城市分段：优先用数据源标记的 isHot（保持接口顺序），没有就退回第一个城市列表的前 8 个。
 */
internal fun hotCitiesOf(cities: List<TransitCity>, override: List<TransitCity>?): List<TransitCity> {
    if (override != null) return override
    val hot = cities.filter { it.isHot }
    return if (hot.isNotEmpty()) hot else cities.take(8)
}

/** 热门城市图标与底色分析结果；backdrop 为 null 表示触发降级，卡片保持默认底色并内缩留白 */
private data class CityLogoArt(
    val bitmap: ImageBitmap,
    val backdrop: Color?
)

/** 图标 URL 是内容寻址的，解码与底色分析只在首次加载时做一次，跨弹窗复用 */
private object CityLogoCache {
    val arts = mutableMapOf<String, CityLogoArt>()
}

private val MUNICIPALITY_NAMES = setOf("北京", "上海", "天津", "重庆")

/** 圆环带采样范围（相对外接圆半径），避开最外层抗锯齿边缘 */
private const val LOGO_RING_INNER = 0.88f
private const val LOGO_RING_OUTER = 0.96f

/** 超出此半径视为圆外区域，用来检测圆外装饰元素 */
private const val LOGO_OUTSIDE_RADIUS = 1.03f

/** 圆外不透明像素占比超过该值说明不是标准纯圆图标，降级 */
private const val LOGO_OUTSIDE_OPAQUE_MAX = 0.02f
private const val LOGO_MIN_RING_SAMPLES = 16

/** 卡片最大 104dp，3x 屏约 312px；缓存 320px 足够清晰且内存只有原图的四分之一 */
private const val LOGO_CACHE_MAX_PX = 320

private fun downscaleLogo(bitmap: ImageBitmap): ImageBitmap {
    val longest = maxOf(bitmap.width, bitmap.height)
    if (longest <= LOGO_CACHE_MAX_PX) return bitmap
    val scale = LOGO_CACHE_MAX_PX.toFloat() / longest
    val targetWidth = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
    val targetHeight = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
    val scaled = ImageBitmap(targetWidth, targetHeight)
    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = Canvas(scaled),
        size = Size(targetWidth.toFloat(), targetHeight.toFloat())
    ) {
        drawImage(
            image = bitmap,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(bitmap.width, bitmap.height),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(targetWidth, targetHeight),
            filterQuality = FilterQuality.High
        )
    }
    return scaled
}

@OptIn(ExperimentalResourceApi::class)
@Composable
private fun rememberCityLogoArt(
    url: String?,
    load: (suspend (String) -> ByteArray?)?
): CityLogoArt? {
    val art by produceState(initialValue = url?.let { CityLogoCache.arts[it] }, url) {
        val target = url ?: return@produceState
        val loader = load ?: return@produceState
        if (value == null) {
            val bytes = runCatching { loader(target) }.getOrNull()
            val result = bytes?.let {
                withContext(Dispatchers.Default) {
                    runCatching {
                        val bitmap = downscaleLogo(it.decodeToImageBitmap())
                        CityLogoArt(bitmap, analyzeLogoBackdrop(bitmap))
                    }.getOrNull()
                }
            }
            if (result != null) CityLogoCache.arts[target] = result
            value = result
        }
    }
    return art
}

/**
 * 采样圆形插画外环的底色，让卡片的四个透明角与圆形同色、视觉上连成一整块。
 * 任一保险触发（圆外有装饰元素 / 圆环采样不足 / 底色过亮）都返回 null，由调用方降级。
 */
private fun analyzeLogoBackdrop(bitmap: ImageBitmap): Color? {
    val width = bitmap.width
    val height = bitmap.height
    if (width < 32 || height < 32) return null
    val pixels = bitmap.toPixelMap()
    val centerX = (width - 1) / 2f
    val centerY = (height - 1) / 2f
    val radius = minOf(width, height) / 2f
    val ringInner2 = (radius * LOGO_RING_INNER).let { it * it }
    val ringOuter2 = (radius * LOGO_RING_OUTER).let { it * it }
    val outside2 = (radius * LOGO_OUTSIDE_RADIUS).let { it * it }
    val step = maxOf(1, minOf(width, height) / 160)

    val reds = ArrayList<Int>(1024)
    val greens = ArrayList<Int>(1024)
    val blues = ArrayList<Int>(1024)
    var outsideTotal = 0
    var outsideOpaque = 0

    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            val dx = x - centerX
            val dy = y - centerY
            val distance2 = dx * dx + dy * dy
            val color = pixels[x, y]
            if (distance2 > outside2) {
                outsideTotal++
                if (color.alpha > 0.08f) outsideOpaque++
            } else if (distance2 in ringInner2..ringOuter2 && color.alpha > 0.9f) {
                reds.add((color.red * 255f).roundToInt())
                greens.add((color.green * 255f).roundToInt())
                blues.add((color.blue * 255f).roundToInt())
            }
            x += step
        }
        y += step
    }

    if (outsideTotal == 0) return null
    val strictCircle = outsideOpaque.toFloat() / outsideTotal <= LOGO_OUTSIDE_OPAQUE_MAX
    if (!strictCircle || reds.size < LOGO_MIN_RING_SAMPLES) return null

    return constrainLogoBackdrop(median(reds), median(greens), median(blues))
}

private fun median(values: MutableList<Int>): Int {
    values.sort()
    val mid = values.size / 2
    return if (values.size % 2 == 0) (values[mid - 1] + values[mid]) / 2 else values[mid]
}

/**
 * 亮度约束：接近纯白会和弹窗背景融在一起，过暗显得压抑；返回 null 即降级。
 * 注意不做调色——浅色插画的 HSL 饱和度普遍接近 1，钳制会改色并让四角与圆缘出现色差，
 * 这里只做接受区间判断，通过的色一律用环带中位数原值，保证无缝。
 */
private fun constrainLogoBackdrop(red: Int, green: Int, blue: Int): Color? {
    val max = maxOf(red, green, blue) / 255f
    val min = minOf(red, green, blue) / 255f
    val lightness = (max + min) / 2f
    if (lightness > 0.94f || lightness < 0.15f) return null
    return Color(red, green, blue)
}

/**
 * 热门城市卡片：圆角正方形图标卡 + 下方城市名 + 省份小字。
 * 图标拉不到时用城市名首字兜底，卡片尺寸和位置不变。
 */
@Composable
private fun HotCityCard(
    city: TransitCity,
    isCurrent: Boolean,
    loadCityLogo: (suspend (String) -> ByteArray?)?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(22.dp)
    val art = rememberCityLogoArt(city.logoUrl, loadCityLogo)
    val fallbackContainer = MaterialTheme.colorScheme.surfaceContainerHigh
    val animationsEnabled = LocalAnimationEnabled.current
    // 底色分析完成后淡入，避免首帧生硬跳变；动画关闭时直接落到最终底色
    val container by animateColorAsState(
        targetValue = art?.backdrop ?: fallbackContainer,
        animationSpec = if (animationsEnabled) tween(durationMillis = 180) else snap(),
        label = "hot_city_container"
    )
    val province = remember(city) {
        if (city.cityName in MUNICIPALITY_NAMES) {
            "直辖市"
        } else {
            city.province.ifBlank { ProvinceCityCatalog.inferProvince(city.cityName, city.cityCode) }
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    val resting = MaterialTheme.colorScheme.onSurface

    Column(
        modifier = modifier
            .width(104.dp)
            .clip(shape)
            .clickable(onClick = onClick)
            .padding(bottom = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = shape,
            color = container,
            contentColor = resting,
            shadowElevation = if (isCurrent) 0.dp else 2.dp,
            border = if (isCurrent) BorderStroke(2.dp, accent) else null,
            modifier = Modifier.size(104.dp)
        ) {
            when {
                art == null -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = city.cityName.take(1),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                art.backdrop != null -> Image(
                    bitmap = art.bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )

                // 降级：非标准圆形或底色不可用时，保持默认底色并内缩留白
                else -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp)
                ) {
                    Image(
                        bitmap = art.bitmap,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = city.cityName,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (isCurrent) accent else resting,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        if (province.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = vectorResource(Res.drawable.ic_my_location),
                    contentDescription = null,
                    modifier = Modifier.size(11.dp),
                    tint = if (isCurrent) accent.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = province,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isCurrent) accent.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 城市选择器的测试 tag */
internal object CityPickerTags {
    /** 城市列表来自离线缓存时的提示（「离线缓存 · 更新于…」） */
    const val CACHE_NOTE = "city_picker_cache_note"
}

/**
 * 全国 480+ 城市三级（省份 → 地级市 → 县级市）选择器 BottomSheet
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CityPickerBottomSheet(
    currentCity: TransitCity,
    locatedCity: TransitCity?,
    selectedProvince: String,
    cities: List<TransitCity>,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSelectProvince: (String) -> Unit,
    onSelectCity: (TransitCity) -> Unit,
    onRelocate: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    hotCities: List<TransitCity>? = null,
    allCities: List<TransitCity> = cities,
    /** 当前连不上数据源的城市名（标记为离线） */
    unreachableCityNames: Set<String> = emptySet(),
    /** 拉取城市图标（数据源声明了图片域名才有值）；为 null 时热门城市只显示文字 */
    loadCityLogo: (suspend (String) -> ByteArray?)? = null,
    /** 城市列表来自离线缓存时的提示（「离线缓存 · 更新于…」）；null = 不提示 */
    cacheNote: String? = null
) {
    val effectiveCities = if (allCities.isNotEmpty()) allCities else cities

    TrackrBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 高度按可用空间自适应：短屏（如 414x736dp）压缩列表，长屏列表更高
                .fillMaxHeight(0.92f)
                .padding(horizontal = 18.dp, vertical = 6.dp)
        ) {
            // 标题与关闭按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = stringResource(BusRes.string.bus_city_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(BusRes.string.bus_city_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (cacheNote != null) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = cacheNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.testTag(CityPickerTags.CACHE_NOTE)
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = vectorResource(Res.drawable.ic_close), contentDescription = stringResource(Res.string.action_close))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 搜索过滤框：内部用 TextFieldState（M3 1.5+ 现代输入 API），和外部 searchQuery 双向同步
            val queryState = rememberTextFieldState(initialText = searchQuery)
            val latestQuery by rememberUpdatedState(searchQuery)
            LaunchedEffect(searchQuery) {
                if (queryState.text.toString() != searchQuery) {
                    queryState.setTextAndPlaceCursorAtEnd(searchQuery)
                }
            }
            LaunchedEffect(queryState) {
                snapshotFlow { queryState.text.toString() }.collect { current ->
                    if (current != latestQuery) onSearchQueryChange(current)
                }
            }
            OutlinedTextField(
                state = queryState,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(BusRes.string.bus_city_search_hint)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = MaterialTheme.shapes.medium,
                leadingIcon = {
                    Icon(imageVector = vectorResource(Res.drawable.ic_search), contentDescription = stringResource(BusRes.string.bus_city_search))
                },
                trailingIcon = {
                    if (queryState.text.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(imageVector = vectorResource(Res.drawable.ic_close), contentDescription = stringResource(BusRes.string.bus_city_clear))
                        }
                    }
                }
            )

            Spacer(modifier = Modifier.height(10.dp))

            if (searchQuery.isNotBlank()) {
                // 搜索结果直接展示
                val matchingCities = remember(effectiveCities, searchQuery) {
                    effectiveCities.mapNotNull { city ->
                        val rank = CitySearchMatcher.rank(
                            query = searchQuery,
                            cityName = city.cityName,
                            pinyin = city.pinyin,
                            prefecture = city.effectivePrefecture,
                            province = city.province.ifBlank {
                                ProvinceCityCatalog.inferProvince(city.cityName, city.cityCode)
                            }
                        )
                        city.takeIf { rank != 99 }?.to(rank)
                    }.sortedBy { it.second }.map { it.first }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(BusRes.string.bus_city_match_count, matchingCities.size),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(
                        items = matchingCities,
                        key = { it.uniqueKey },
                        contentType = { "matching_city" }
                    ) { city ->
                        CityPickerItemRow(
                            city = city,
                            isCurrent = city.matchesCity(currentCity),
                            isLocated = city.matchesCity(locatedCity),
                            onClick = { onSelectCity(city) },
                            showProvinceBadge = true,
                            isCounty = city.isCountyLevel(),
                            isUnreachable = city.cityName in unreachableCityNames,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                        )
                    }
                }
            } else {
                // 非搜索状态：顶部定位与热门城市
                val effectiveHotCities = remember(effectiveCities, hotCities) {
                    hotCitiesOf(effectiveCities, hotCities)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Surface(
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .then(
                                if (locatedCity != null) {
                                    Modifier.clickable { onSelectCity(locatedCity) }
                                } else {
                                    Modifier
                                }
                            ),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = vectorResource(Res.drawable.ic_my_location),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            val locatedLabel = locatedCity?.let { loc ->
                                val trail = loc.prefectureTrail()
                                if (trail.isNotBlank()) "${loc.cityName} · $trail" else loc.cityName
                            }
                            Text(
                                text = if (locatedLabel != null) {
                                    stringResource(BusRes.string.bus_city_located_name, locatedLabel)
                                } else {
                                    stringResource(BusRes.string.bus_city_selected_name, currentCity.cityName)
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onRelocate() },
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = vectorResource(Res.drawable.ic_my_location),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(Res.string.action_relocate),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 热门城市：横向滑动的圆角方卡片
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "热门城市",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "共 ${effectiveHotCities.size} 个",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    items(
                        items = effectiveHotCities,
                        key = { "hot_${it.uniqueKey}" },
                        contentType = { "hot_city_card" }
                    ) { city ->
                        HotCityCard(
                            city = city,
                            isCurrent = city.matchesCity(currentCity),
                            loadCityLogo = loadCityLogo,
                            onClick = { onSelectCity(city) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // 省份-城市双列联动选择器
                val provinceMap = remember(effectiveCities) {
                    val map = linkedMapOf<String, MutableList<TransitCity>>()
                    for (p in ProvinceCityCatalog.PROVINCE_ORDER) {
                        map[p] = mutableListOf()
                    }
                    for (city in effectiveCities) {
                        val prov = city.province.ifBlank { ProvinceCityCatalog.inferProvince(city.cityName) }
                        val list = map.getOrPut(prov) { mutableListOf() }
                        list.add(city)
                    }
                    map.filterValues { it.isNotEmpty() }
                }

                val availableProvinces = remember(provinceMap) { provinceMap.keys.toList() }
                val activeProvince = if (selectedProvince in provinceMap.keys) {
                    selectedProvince
                } else {
                    availableProvinces.firstOrNull() ?: "直辖市"
                }
                val provinceCities = provinceMap[activeProvince].orEmpty()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    // 左侧省份列表 (width 116.dp)
                    Surface(
                        modifier = Modifier
                            .width(116.dp)
                            .fillMaxHeight(),
                        shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    ) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            items(
                                items = availableProvinces,
                                key = { it },
                                contentType = { "available_province" }
                            ) { prov ->
                                val isSelected = prov == activeProvince
                                val count = provinceMap[prov]?.size ?: 0
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectProvince(prov) },
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.surface
                                    } else {
                                        Color.Transparent
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 12.dp, horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (isSelected) {
                                            Box(
                                                modifier = Modifier
                                                    .width(4.dp)
                                                    .height(18.dp)
                                                    .background(
                                                        MaterialTheme.colorScheme.primary,
                                                        CircleShape
                                                    )
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                        } else {
                                            Spacer(modifier = Modifier.width(10.dp))
                                        }

                                        Text(
                                            text = prov,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                            ),
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.weight(1f)
                                        )

                                        Text(
                                            text = "$count",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                                            } else {
                                                MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                                            }
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                    }
                                }
                            }
                        }
                    }

                    // 右侧城市列表 (weight 1f, padding(start = 10.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(start = 10.dp)
                    ) {
                        Text(
                            text = stringResource(BusRes.string.bus_city_province_count, activeProvince, provinceCities.size),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
                        )

                        val provinceRows = remember(provinceCities) { buildCityPickerRows(provinceCities) }

                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(
                                items = provinceRows,
                                key = { it.key },
                                contentType = { row ->
                                    when (row) {
                                        is CityPickerRow.City -> "province_city"
                                        is CityPickerRow.County -> "province_county"
                                        is CityPickerRow.PrefectureHeader -> "prefecture_header"
                                    }
                                }
                            ) { row ->
                                when (row) {
                                    is CityPickerRow.City -> CityPickerItemRow(
                                        city = row.city,
                                        isCurrent = row.city.matchesCity(currentCity),
                                        isLocated = row.city.matchesCity(locatedCity),
                                        onClick = { onSelectCity(row.city) },
                                        showProvinceBadge = false,
                                        isUnreachable = row.city.cityName in unreachableCityNames,
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                                    )

                                    is CityPickerRow.County -> CityPickerItemRow(
                                        city = row.city,
                                        isCurrent = row.city.matchesCity(currentCity),
                                        isLocated = row.city.matchesCity(locatedCity),
                                        onClick = { onSelectCity(row.city) },
                                        showProvinceBadge = false,
                                        isCounty = true,
                                        isUnreachable = row.city.cityName in unreachableCityNames,
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                                    )

                                    is CityPickerRow.PrefectureHeader -> PrefectureHeaderRow(row.name, row.province)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
