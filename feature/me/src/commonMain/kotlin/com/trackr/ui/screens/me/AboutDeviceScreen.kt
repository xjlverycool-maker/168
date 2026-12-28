@file:OptIn(ExperimentalMaterial3Api::class)

package com.trackr.ui.screens.me

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.action_back
import com.trackr.core.designsystem.resources.ic_back
import com.trackr.feature.me.resources.Res as MeRes
import com.trackr.feature.me.resources.about_device_copied_all
import com.trackr.feature.me.resources.about_device_copied_row
import com.trackr.feature.me.resources.about_device_copy_all
import com.trackr.feature.me.resources.about_device_copy_failed
import com.trackr.feature.me.resources.about_device_loading
import com.trackr.feature.me.resources.about_device_unsupported
import com.trackr.feature.me.resources.me_about_device_title
import com.trackr.ui.platform.plainTextClipEntry
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

private val DeviceCardShape = RoundedCornerShape(24.dp)
private val DeviceBadgeShape = RoundedCornerShape(12.dp)

/**
 * 「关于本机」页（仅 Android：`DeviceInfoProvider` 只在 `:androidApp` 绑定，iOS 不显示入口）。
 *
 * 顶部主卡片显示市场名称（读不到用型号）与厂商系统标签（如 HyperOS 2.0）；
 * 下方按「设备信息 / 系统 / 硬件与存储 / 屏幕 / 应用」分组，每行「名称 — 值」，长文本自动换行。
 * 底部「复制信息」把全部字段以「名称：值」复制到剪贴板并弹 Toast；单行长按也可复制。
 */
@Composable
fun AboutDeviceScreen(
    state: AboutDeviceUiState,
    onEvent: (AboutDeviceEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val showToast = rememberToastLauncher()
    val copiedAllText = stringResource(MeRes.string.about_device_copied_all)
    val copyFailedText = stringResource(MeRes.string.about_device_copy_failed)

    fun copyText(text: String, toast: String) {
        if (text.isBlank()) return
        scope.launch {
            val ok = runCatching { clipboard.setClipEntry(plainTextClipEntry(text)) }.isSuccess
            showToast(if (ok) toast else copyFailedText)
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(MeRes.string.me_about_device_title),
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { onEvent(AboutDeviceEvent.Back) }) {
                        Icon(
                            imageVector = vectorResource(Res.drawable.ic_back),
                            contentDescription = stringResource(Res.string.action_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { paddingValues ->
        when {
            !state.supported -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(MeRes.string.about_device_unsupported),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            !state.loaded && state.loading -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(MeRes.string.about_device_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "header", contentType = "device_header") {
                    DeviceHeaderCard(title = state.headerTitle, osBadge = state.osBadge)
                }

                items(
                    items = state.sections,
                    key = { it.title },
                    contentType = { "device_section" }
                ) { section ->
                    DeviceSectionCard(
                        section = section,
                        onRowLongClick = { row, toast ->
                            copyText(
                                "${row.label}：${row.value}",
                                toast
                            )
                        }
                    )
                }

                item(key = "copy_all", contentType = "copy_button") {
                    Button(
                        onClick = { copyText(state.copyText, copiedAllText) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("about_device_copy_all")
                    ) {
                        Text(text = stringResource(MeRes.string.about_device_copy_all))
                    }
                }
                // 新增：底部数据来源与开源致谢卡片
                item(key = "device_attribution_footer", contentType = "attribution_footer") {
                    DeviceInfoAttributionFooter()
                }
            }
        }
    }
}


/** 顶部主卡片：市场名称或型号 + 厂商系统标签 */
@Composable
private fun DeviceHeaderCard(
    title: String,
    osBadge: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("about_device_header"),
        shape = DeviceCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Surface(
                shape = DeviceBadgeShape,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = osBadge,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun DeviceSectionCard(
    section: DeviceInfoSection,
    onRowLongClick: (DeviceInfoRow, String) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = DeviceCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(
                text = section.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
            section.rows.forEachIndexed { index, row ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                }
                val copiedToast = stringResource(MeRes.string.about_device_copied_row, row.label)
                InfoRow(row = row, onLongClick = { onRowLongClick(row, copiedToast) })
            }
        }
    }
}

/** 单行「名称 — 值」：长文本自然换行；长按复制该行 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InfoRow(
    row: DeviceInfoRow,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = {}, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = row.label,
            modifier = Modifier.weight(0.4f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = row.value,
            modifier = Modifier.weight(0.6f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
