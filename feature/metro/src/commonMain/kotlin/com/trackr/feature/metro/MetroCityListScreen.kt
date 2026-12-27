@file:OptIn(ExperimentalMaterial3Api::class)

package com.trackr.feature.metro

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.ic_back
import com.trackr.core.model.MetroCity
import org.jetbrains.compose.resources.vectorResource

/**
 * 「地铁城市」：高德地铁城市目录（`citylist.json`），每张卡展示城市名与行政区划码（`adcode`），
 * 图标用城市名首字圆标占位。自适应列宽保证手机竖屏一行 3～4 个；点击携带 `cityCode` 打开对应线网页。
 */
@Composable
fun MetroCityListScreen(
    state: MetroCityListUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenCity: (MetroCity) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: @Composable (MetroCity, Modifier) -> Unit = { city, iconModifier ->
        MetroCityIcon(city = city, modifier = iconModifier)
    }
) {
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("地铁城市", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("metro_cities_back")) {
                        Icon(vectorResource(Res.drawable.ic_back), contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        when {
            state.isLoading && state.cities.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("正在加载地铁城市…", style = MaterialTheme.typography.bodyMedium)
                }
            }

            state.error != null && state.cities.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(state.error, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onRetry, modifier = Modifier.testTag("metro_cities_retry")) {
                        Text("重新加载")
                    }
                }
            }

            else -> Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding)
            ) {
                Text(
                    text = "共 ${state.cities.size} 个城市 · 点击卡片进入地铁线网",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 8.dp)
                )
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 86.dp),
                    modifier = Modifier.fillMaxSize().testTag("metro_city_grid"),
                    contentPadding = PaddingValues(start = 16.dp, top = 2.dp, end = 16.dp, bottom = 24.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
                ) {
                    items(state.cities, key = { it.cityCode }) { city ->
                        MetroCityCard(
                            city = city,
                            onClick = { onOpenCity(city) },
                            iconContent = { iconModifier -> iconContent(city, iconModifier) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetroCityCard(
    city: MetroCity,
    onClick: () -> Unit,
    iconContent: @Composable (Modifier) -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("metro_city_card_${city.cityCode}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            iconContent(Modifier.size(52.dp).testTag("metro_city_icon_${city.cityCode}"))
            Spacer(Modifier.height(8.dp))
            Text(
                text = city.cityName,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, lineHeight = 17.sp),
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "行政码 ${city.adcode}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

/** 城市标识：高德城市表不带图标，统一用城市名首字圆标；模型带 `iconUrl` 时覆盖加载。 */
@Composable
internal fun MetroCityIcon(city: MetroCity, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = city.cityName.take(1),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (city.iconUrl.isNotBlank()) {
            AsyncImage(
                model = city.iconUrl,
                contentDescription = "${city.cityName}地铁标识",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
