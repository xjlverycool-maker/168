@file:OptIn(ExperimentalMaterial3Api::class)

package com.trackr.ui.screens.me

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.action_back
import com.trackr.core.designsystem.resources.action_close
import com.trackr.core.designsystem.resources.action_retry
import com.trackr.core.model.AppUpdateInstallState
import com.trackr.feature.me.resources.Res as MeRes
import com.trackr.feature.me.resources.me_about_beta_updates
import com.trackr.feature.me.resources.me_about_beta_updates_desc
import com.trackr.feature.me.resources.me_about_brand_title
import com.trackr.feature.me.resources.me_about_cancel_download
import com.trackr.feature.me.resources.me_about_changelog
import com.trackr.feature.me.resources.me_about_check_failed
import com.trackr.feature.me.resources.me_about_check_failed_retry
import com.trackr.feature.me.resources.me_about_auto_check_update
import com.trackr.feature.me.resources.me_about_auto_check_update_desc
import com.trackr.feature.me.resources.me_about_check_update
import com.trackr.feature.me.resources.me_about_checking
import com.trackr.feature.me.resources.me_about_copied_link
import com.trackr.feature.me.resources.me_about_copy_failed
import com.trackr.feature.me.resources.me_about_copy_link
import com.trackr.feature.me.resources.me_about_current_version
import com.trackr.feature.me.resources.me_about_data_body
import com.trackr.feature.me.resources.me_about_disclaimer_body
import com.trackr.feature.me.resources.me_about_disclaimer_title
import com.trackr.feature.me.resources.me_about_downloading
import com.trackr.feature.me.resources.me_about_downloading_bytes
import com.trackr.feature.me.resources.me_about_feature_metro_desc
import com.trackr.feature.me.resources.me_about_feature_metro_title
import com.trackr.feature.me.resources.me_about_feature_privacy_desc
import com.trackr.feature.me.resources.me_about_feature_privacy_title
import com.trackr.feature.me.resources.me_about_feature_rules_desc
import com.trackr.feature.me.resources.me_about_feature_rules_title
import com.trackr.feature.me.resources.me_about_feature_theme_desc
import com.trackr.feature.me.resources.me_about_feature_theme_title
import com.trackr.feature.me.resources.me_about_feature_weather_desc
import com.trackr.feature.me.resources.me_about_feature_weather_title
import com.trackr.feature.me.resources.me_about_fork_subtitle
import com.trackr.feature.me.resources.me_about_fork_title
import com.trackr.feature.me.resources.me_about_got_it
import com.trackr.feature.me.resources.me_about_go_download
import com.trackr.feature.me.resources.me_about_install_again
import com.trackr.feature.me.resources.me_about_install_launched
import com.trackr.feature.me.resources.me_about_install_permission
import com.trackr.feature.me.resources.me_about_install_in_app
import com.trackr.feature.me.resources.me_about_install_retry
import com.trackr.feature.me.resources.me_about_ignore_this_version
import com.trackr.feature.me.resources.me_about_latest
import com.trackr.feature.me.resources.me_about_latest_body
import com.trackr.feature.me.resources.me_about_manual_check_hint
import com.trackr.feature.me.resources.me_about_license_dialog_confirm
import com.trackr.feature.me.resources.me_about_license_dialog_title
import com.trackr.feature.me.resources.me_about_license_full
import com.trackr.feature.me.resources.me_about_license_note
import com.trackr.feature.me.resources.me_about_license_summary
import com.trackr.feature.me.resources.me_about_license_view
import com.trackr.feature.me.resources.me_about_live_body_1
import com.trackr.feature.me.resources.me_about_live_body_2
import com.trackr.feature.me.resources.me_about_live_title
import com.trackr.feature.me.resources.me_about_new_version
import com.trackr.feature.me.resources.me_about_new_version_name
import com.trackr.feature.me.resources.me_about_open_install_settings
import com.trackr.feature.me.resources.me_about_publish_time
import com.trackr.feature.me.resources.me_about_release_notes
import com.trackr.feature.me.resources.me_about_tagline
import com.trackr.feature.me.resources.me_about_title
import com.trackr.feature.me.resources.me_about_up_to_date
import com.trackr.feature.me.resources.me_about_update_title
import com.trackr.feature.me.resources.me_about_upstream_repo_label
import com.trackr.feature.me.resources.me_about_upstream_title
import com.trackr.feature.me.resources.me_about_version_pill
import com.trackr.feature.me.resources.me_about_version_pill_no_code
import com.trackr.feature.me.resources.me_about_version_unknown
import com.trackr.feature.me.resources.me_app_name
import com.trackr.ui.animation.LocalAnimationEnabled
import com.trackr.ui.platform.plainTextClipEntry
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private val AboutCardShape = RoundedCornerShape(24.dp)
private val AboutInnerShape = RoundedCornerShape(8.dp)

/**
 * 关于页（commonMain）。
 *
 * 自上而下：品牌头（图标 / 名称 / 版本胶囊 / 定位说明）→ 工作副本特性 → 版本与更新 → 上游溯源与 MIT 许可证 → 免责与合规说明。
 * 所有卡片统一 24dp 圆角 + 16dp 内边距，卡片内嵌容器按 `24 - 16 = 8dp` 同心圆角；
 * 图标全部走 [TrackrIcons]，颜色全部走 `MaterialTheme.colorScheme` 角色配对，不引入阴影叠加。
 * 「检查更新」只有 Android 有（[AboutUiState.canCheckUpdates]，§2.9）；iOS 走 App Store，该行不显示。
 */
@Composable
fun AboutScreen(
    state: AboutUiState,
    onEvent: (AboutEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val showToast = rememberToastLauncher()
    val copiedLinkText = stringResource(MeRes.string.me_about_copied_link)
    val copyFailedText = stringResource(MeRes.string.me_about_copy_failed)
    var showLicenseDialog by rememberSaveable { mutableStateOf(false) }

    fun copyProjectLink() {
        scope.launch {
            val ok = runCatching { clipboard.setClipEntry(plainTextClipEntry(PROJECT_URL)) }.isSuccess
            showToast(if (ok) copiedLinkText else copyFailedText)
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(MeRes.string.me_about_title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { onEvent(AboutEvent.Back) }) {
                        Icon(
                            imageVector = TrackrIcons.Back,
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(paddingValues)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            BrandHeader(state = state)

            if (state.canCheckUpdates || state.showLiveUpdateNote) {
                AboutUpdateCard(state = state, onEvent = onEvent)
            }

            ForkFeaturesCard()

            UpstreamLicenseCard(
                onOpenRepo = { uriHandler.openUri(PROJECT_URL) },
                onCopyLink = ::copyProjectLink,
                onShowLicense = { showLicenseDialog = true }
            )

            DisclaimerCard()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Copyright (c) 2026 busonroad contributors",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    if (showLicenseDialog) {
        LicenseDialog(onDismiss = { showLicenseDialog = false })
    }

    UpdateDialogs(
        update = state.update,
        install = state.install,
        canInstallInApp = state.canCheckUpdates,
        onStartInstall = { onEvent(AboutEvent.StartInstall) },
        onCancelInstall = { onEvent(AboutEvent.CancelInstall) },
        onOpenInstallSettings = { onEvent(AboutEvent.OpenInstallSettings) },
        onRetryInstall = { onEvent(AboutEvent.RetryInstall) },
        onOpenDownloadPage = { uriHandler.openUri(it) },
        onRetry = { onEvent(AboutEvent.CheckForUpdates) },
        onDismiss = { onEvent(AboutEvent.DismissUpdateDialog) }
    )
}

/** 品牌头：应用图标、标题、版本胶囊与一句话定位；无装饰边框或渐变 */
@Composable
private fun BrandHeader(state: AboutUiState, modifier: Modifier = Modifier) {
    val versionLabel = when {
        state.versionName.isBlank() -> stringResource(MeRes.string.me_about_version_unknown)
        state.versionCode > 0 -> stringResource(MeRes.string.me_about_version_pill, state.versionName, state.versionCode)
        else -> stringResource(MeRes.string.me_about_version_pill_no_code, state.versionName)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = AboutCardShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .size(72.dp)
                .testTag("about_app_icon")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = TrackrIcons.DirectionsBus,
                    contentDescription = stringResource(MeRes.string.me_app_name),
                    modifier = Modifier.size(40.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = stringResource(MeRes.string.me_about_brand_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(8.dp))

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.testTag("about_version_pill")
        ) {
            Text(
                text = versionLabel,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = stringResource(MeRes.string.me_about_tagline),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

/** 工作副本相对上游扩展的能力清单 */
@Composable
private fun ForkFeaturesCard(modifier: Modifier = Modifier) {
    val features = listOf(
        ForkFeature(
            icon = TrackrIcons.Edit,
            title = stringResource(MeRes.string.me_about_feature_rules_title),
            description = stringResource(MeRes.string.me_about_feature_rules_desc)
        ),
        ForkFeature(
            icon = TrackrIcons.Metro,
            title = stringResource(MeRes.string.me_about_feature_metro_title),
            description = stringResource(MeRes.string.me_about_feature_metro_desc)
        ),
        ForkFeature(
            icon = TrackrIcons.WeatherRain,
            title = stringResource(MeRes.string.me_about_feature_weather_title),
            description = stringResource(MeRes.string.me_about_feature_weather_desc)
        ),
        ForkFeature(
            icon = TrackrIcons.VerifiedUser,
            title = stringResource(MeRes.string.me_about_feature_privacy_title),
            description = stringResource(MeRes.string.me_about_feature_privacy_desc)
        ),
        ForkFeature(
            icon = TrackrIcons.Swap,
            title = stringResource(MeRes.string.me_about_feature_theme_title),
            description = stringResource(MeRes.string.me_about_feature_theme_desc)
        )
    )
    AboutCard(
        modifier = modifier.testTag("about_features_card"),
        title = stringResource(MeRes.string.me_about_fork_title),
        subtitle = stringResource(MeRes.string.me_about_fork_subtitle)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            features.forEach { feature ->
                FeatureRow(feature = feature)
            }
        }
    }
}

private data class ForkFeature(
    val icon: ImageVector,
    val title: String,
    val description: String
)

@Composable
private fun FeatureRow(feature: ForkFeature, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = AboutInnerShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = feature.icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = feature.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = feature.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 版本更新偏好与发版信息查看：手动入口始终可用，自动检查与提示由独立开关控制 */
@Composable
private fun AboutUpdateCard(
    state: AboutUiState,
    onEvent: (AboutEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    AboutCard(
        modifier = modifier.testTag("about_update_card"),
        title = stringResource(MeRes.string.me_about_update_title)
    ) {
        if (state.canCheckUpdates) {
            ManualCheckRow(state = state, onClick = { onEvent(AboutEvent.CheckForUpdates) })
            DottedDivider()
            AutoCheckUpdatesRow(
                checked = state.autoCheckUpdateEnabled,
                onCheckedChange = { onEvent(AboutEvent.SetAutoCheckUpdateEnabled(it)) }
            )
            BetaUpdatesRow(
                checked = state.betaUpdates,
                onCheckedChange = { onEvent(AboutEvent.SetBetaUpdates(it)) }
            )
        }
        if (state.showLiveUpdateNote) {
            if (state.canCheckUpdates) DottedDivider()
            TextBlock(
                title = stringResource(MeRes.string.me_about_live_title),
                body = stringResource(MeRes.string.me_about_live_body_1) +
                    stringResource(MeRes.string.me_about_live_body_2)
            )
        }
    }
}

/** 上游仓库溯源与 MIT 许可证入口 */
@Composable
private fun UpstreamLicenseCard(
    onOpenRepo: () -> Unit,
    onCopyLink: () -> Unit,
    onShowLicense: () -> Unit,
    modifier: Modifier = Modifier
) {
    AboutCard(
        modifier = modifier.testTag("about_upstream_card"),
        title = stringResource(MeRes.string.me_about_upstream_title)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                onClick = onOpenRepo,
                shape = AboutInnerShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("about_repo_row")
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = TrackrIcons.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(MeRes.string.me_about_upstream_repo_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "5151561/Trackr",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = PROJECT_URL,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 2
                        )
                    }
                    IconButton(
                        onClick = onCopyLink,
                        modifier = Modifier.testTag("about_copy_link")
                    ) {
                        Icon(
                            imageVector = TrackrIcons.Copy,
                            contentDescription = stringResource(MeRes.string.me_about_copy_link),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Surface(
                onClick = onShowLicense,
                shape = AboutInnerShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("about_license_row")
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = TrackrIcons.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(MeRes.string.me_about_license_summary),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(MeRes.string.me_about_license_view),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Icon(
                        imageVector = TrackrIcons.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Text(
                text = stringResource(MeRes.string.me_about_license_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 免责与合规说明：中性、严谨，不夸大也不回避 */
@Composable
private fun DisclaimerCard(modifier: Modifier = Modifier) {
    AboutCard(
        modifier = modifier.testTag("about_disclaimer_card"),
        title = stringResource(MeRes.string.me_about_disclaimer_title),
        leadingIcon = TrackrIcons.Warning
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(MeRes.string.me_about_disclaimer_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(MeRes.string.me_about_data_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 统一的 24dp 卡片骨架：标题（可带线性图标）+ 副标题 + 16dp 内边距内容 */
@Composable
private fun AboutCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = AboutCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            content()
        }
    }
}

/** MIT 许可证原文弹窗：24dp 圆角 + 可滚动正文 */
@Composable
private fun LicenseDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("about_license_dialog"),
        shape = AboutCardShape,
        icon = {
            Icon(
                imageVector = TrackrIcons.VerifiedUser,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = stringResource(MeRes.string.me_about_license_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = stringResource(MeRes.string.me_about_license_full),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
                    .testTag("about_license_text")
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(MeRes.string.me_about_license_dialog_confirm))
            }
        }
    )
}

/** 手动「检查更新 / 发行说明」独立入口：展示当前版本 vX.Y.Z，始终可用，不受自动检查开关限制 */
@Composable
private fun ManualCheckRow(state: AboutUiState, onClick: () -> Unit) {
    val animationsEnabled = LocalAnimationEnabled.current
    val checking = state.update is AboutUpdateUiState.Checking
    // 下载安装包时别再点出新的一次检查，否则正在下载的弹窗会被换成「正在检查」
    val busy = checking || state.install is AppUpdateInstallState.Downloading
    val showAutoBadge = state.autoCheckUpdateEnabled &&
        state.autoDetectedUpdate != null &&
        state.update !is AboutUpdateUiState.HasUpdate
    val newVersionBadge: @Composable () -> Unit = {
        Surface(
            shape = AboutInnerShape,
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Text(
                text = stringResource(MeRes.string.me_about_new_version),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !busy, onClick = onClick)
            .padding(vertical = 10.dp)
            .testTag("about_manual_check_row"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = AboutInnerShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = TrackrIcons.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(MeRes.string.me_about_check_update),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(MeRes.string.me_about_current_version, state.versionName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (animationsEnabled) {
            AnimatedVisibility(visible = showAutoBadge) { newVersionBadge() }
        } else if (showAutoBadge) {
            newVersionBadge()
        }
        when (val update = state.update) {
            is AboutUpdateUiState.Checking -> {
                if (animationsEnabled) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = stringResource(MeRes.string.me_about_checking),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            is AboutUpdateUiState.HasUpdate -> newVersionBadge()
            is AboutUpdateUiState.UpToDate -> Text(
                text = stringResource(MeRes.string.me_about_up_to_date),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
            is AboutUpdateUiState.Error -> Text(
                text = stringResource(MeRes.string.me_about_check_failed_retry),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            AboutUpdateUiState.Idle -> Text(
                text = stringResource(MeRes.string.me_about_manual_check_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/** 「自动检查更新」开关：控制启动 / 前台自动请求与提示角标，不影响手动入口 */
@Composable
private fun AutoCheckUpdatesRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 10.dp)
            .testTag("switch_auto_check_update"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(MeRes.string.me_about_auto_check_update),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(MeRes.string.me_about_auto_check_update_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** 「接收测试版」开关：整行可点 */
@Composable
private fun BetaUpdatesRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(MeRes.string.me_about_beta_updates),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(MeRes.string.me_about_beta_updates_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun TextBlock(title: String, body: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DottedDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = 8.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    )
}

/** 更新检查的三种结果弹窗；Idle / Checking 不弹 */
@Composable
private fun UpdateDialogs(
    update: AboutUpdateUiState,
    install: AppUpdateInstallState,
    canInstallInApp: Boolean,
    onStartInstall: () -> Unit,
    onCancelInstall: () -> Unit,
    onOpenInstallSettings: () -> Unit,
    onRetryInstall: () -> Unit,
    onOpenDownloadPage: (String) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    when (update) {
        is AboutUpdateUiState.HasUpdate -> {
            val downloading = install is AppUpdateInstallState.Downloading
            // M3 1.5+：锚点仅 Hidden / Expanded，零弃用警告；发行说明完整展示且绝不强制升级
            val sheetState = rememberBottomSheetState(
                initialValue = SheetValue.Expanded,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
            )
            ModalBottomSheet(
                onDismissRequest = { if (!downloading) onDismiss() },
                sheetState = sheetState,
                modifier = Modifier.testTag("about_release_notes_sheet")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = TrackrIcons.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(MeRes.string.me_about_release_notes),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = stringResource(MeRes.string.me_about_new_version_name, update.updateInfo.versionName),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!update.updateInfo.publishTime.isNullOrBlank()) {
                        Text(
                            text = stringResource(MeRes.string.me_about_publish_time, update.updateInfo.publishTime.toString()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = stringResource(MeRes.string.me_about_changelog),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        shape = AboutInnerShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = update.updateInfo.changelog,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    InstallStatus(install)
                    Button(
                        onClick = { onOpenDownloadPage(update.updateInfo.downloadUrl) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .testTag("btn_go_download")
                    ) {
                        Text(stringResource(MeRes.string.me_about_go_download))
                    }
                    OutlinedButton(
                        onClick = {
                            if (downloading) onCancelInstall()
                            onDismiss()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .testTag("btn_ignore_version")
                    ) {
                        Text(stringResource(MeRes.string.me_about_ignore_this_version))
                    }
                    if (canInstallInApp) {
                        TextButton(
                            onClick = {
                                when (install) {
                                    is AppUpdateInstallState.Downloading -> onCancelInstall()
                                    AppUpdateInstallState.AwaitingPermission -> onOpenInstallSettings()
                                    AppUpdateInstallState.Launched -> onRetryInstall()
                                    is AppUpdateInstallState.Failed -> onStartInstall()
                                    AppUpdateInstallState.Idle -> onStartInstall()
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_install_in_app")
                        ) {
                            Text(
                                stringResource(
                                    when (install) {
                                        is AppUpdateInstallState.Downloading -> MeRes.string.me_about_cancel_download
                                        AppUpdateInstallState.AwaitingPermission -> MeRes.string.me_about_open_install_settings
                                        AppUpdateInstallState.Launched -> MeRes.string.me_about_install_again
                                        is AppUpdateInstallState.Failed -> MeRes.string.me_about_install_retry
                                        AppUpdateInstallState.Idle -> MeRes.string.me_about_install_in_app
                                    }
                                )
                            )
                        }
                    }
                }
            }
        }

        is AboutUpdateUiState.UpToDate -> AlertDialog(
            onDismissRequest = onDismiss,
            shape = AboutCardShape,
            icon = {
                Icon(
                    imageVector = TrackrIcons.Check,
                    contentDescription = stringResource(MeRes.string.me_about_latest),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = stringResource(MeRes.string.me_about_latest),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = stringResource(MeRes.string.me_about_latest_body, update.currentVersionName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(MeRes.string.me_about_got_it)) }
            }
        )

        is AboutUpdateUiState.Error -> AlertDialog(
            onDismissRequest = onDismiss,
            shape = AboutCardShape,
            icon = {
                Icon(
                    imageVector = TrackrIcons.Warning,
                    contentDescription = stringResource(MeRes.string.me_about_check_failed),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = stringResource(MeRes.string.me_about_check_failed),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = update.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(onClick = onRetry) { Text(stringResource(Res.string.action_retry)) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) }
            }
        )

        AboutUpdateUiState.Idle, AboutUpdateUiState.Checking -> Unit
    }
}

/** 更新弹窗里的下载 / 授权 / 安装状态 */
@Composable
private fun InstallStatus(install: AppUpdateInstallState) {
    val animationsEnabled = LocalAnimationEnabled.current
    when (install) {
        is AppUpdateInstallState.Downloading -> {
            if (install.totalBytes > 0) {
                LinearProgressIndicator(
                    progress = {
                        (install.downloadedBytes.toFloat() / install.totalBytes.toFloat()).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(
                        MeRes.string.me_about_downloading,
                        ((install.downloadedBytes * 100) / install.totalBytes).toInt()
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                // 服务器没给总长度：转圈 + 已下载多少兆；关闭动画时退化为静态进度，避免无限帧请求
                if (animationsEnabled) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(progress = { 0.3f }, modifier = Modifier.fillMaxWidth())
                }
                Text(
                    text = stringResource(
                        MeRes.string.me_about_downloading_bytes,
                        (install.downloadedBytes / (1024 * 1024)).toInt()
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        AppUpdateInstallState.AwaitingPermission -> Text(
            text = stringResource(MeRes.string.me_about_install_permission),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        AppUpdateInstallState.Launched -> Text(
            text = stringResource(MeRes.string.me_about_install_launched),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )

        is AppUpdateInstallState.Failed -> Text(
            text = install.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )

        AppUpdateInstallState.Idle -> Unit
    }
}
