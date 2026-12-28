package com.trackr.ui.screens.me

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.repository.SettingsRepository
import com.trackr.core.model.ThemeColorSource
import com.trackr.core.model.ThemeColors
import com.trackr.core.model.ThemeScheme
import com.trackr.core.model.ThemeSchemeCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class ThemeSchemesUiState(
    val schemes: List<ThemeScheme> = emptyList(),
    /** 正在用的方案 id（[com.trackr.core.model.ThemeColorSource.Imported] 时才有） */
    val activeId: String? = null,
    val pasteOpen: Boolean = false,
    val pasteText: String = "",
    val notice: String? = null,
    val noticeIsError: Boolean = false,
    /** 主题解码成功并保存/切换后递增的一次性庆祝事件 ID（0 表示本次还没成功导入过） */
    val themeImportCelebrationId: Long = 0L,
)

sealed interface ThemeSchemesEvent {
    data object Back : ThemeSchemesEvent
    data object PickFile : ThemeSchemesEvent
    data class FileLoaded(val text: String, val displayName: String?) : ThemeSchemesEvent
    data class FileFailed(val message: String) : ThemeSchemesEvent
    data class AddBuiltIn(val scheme: ThemeScheme) : ThemeSchemesEvent
    data object OpenPaste : ThemeSchemesEvent
    data object DismissPaste : ThemeSchemesEvent
    data class PasteChanged(val text: String) : ThemeSchemesEvent
    data object ImportPasted : ThemeSchemesEvent
    data class Apply(val id: String) : ThemeSchemesEvent
    data class Delete(val id: String) : ThemeSchemesEvent
    data class Export(val id: String) : ThemeSchemesEvent
    data object ExportCurrent : ThemeSchemesEvent
    data class ShowNotice(val text: String, val isError: Boolean = false) : ThemeSchemesEvent
    data object DismissNotice : ThemeSchemesEvent
}

/** 导出文件名：去掉文件系统不认的字符 */
internal fun ThemeScheme.exportFileName(): String {
    val safe = name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim()
    return "${safe.ifEmpty { "theme" }}.json"
}

/**
 * 「导入的主题」页：导入（文件 / 粘贴）→ 存进设置并立刻启用；点卡片切换；删除。
 * 导出内容由页面层生成（当前生效的配色在 Compose 里），这里只管存档。
 */
class ThemeSchemesViewModel(private val settings: SettingsRepository) : ViewModel() {

    private data class Local(
        val pasteOpen: Boolean = false,
        val pasteText: String = "",
        val notice: String? = null,
        val noticeIsError: Boolean = false,
        val celebrationId: Long = 0L,
    )

    private val local = MutableStateFlow(Local())

    val uiState = combine(settings.themeColors, local, ::snapshot).stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        snapshot(settings.themeColors.value, local.value),
    )

    fun onEvent(event: ThemeSchemesEvent) {
        // 读仓库而不是异步合并出来的界面状态：连点时每一次选择都要留下来
        val colors = settings.themeColors.value
        when (event) {
            // 这几项由页面层处理（返回、调起系统文件选择器 / 保存器）
            ThemeSchemesEvent.Back,
            ThemeSchemesEvent.PickFile,
            ThemeSchemesEvent.ExportCurrent,
            is ThemeSchemesEvent.Export -> Unit
            is ThemeSchemesEvent.FileLoaded -> importScheme(colors, event.text, event.displayName)
            is ThemeSchemesEvent.FileFailed -> showNotice(event.message, isError = true)
            is ThemeSchemesEvent.AddBuiltIn -> saveAndActivate(colors, event.scheme)
            ThemeSchemesEvent.OpenPaste -> local.update { it.copy(pasteOpen = true) }
            ThemeSchemesEvent.DismissPaste -> local.update { it.copy(pasteOpen = false) }
            is ThemeSchemesEvent.PasteChanged -> local.update { it.copy(pasteText = event.text) }
            ThemeSchemesEvent.ImportPasted -> importScheme(colors, local.value.pasteText, null)
            is ThemeSchemesEvent.Apply -> applyScheme(colors, event.id)
            is ThemeSchemesEvent.Delete -> deleteScheme(colors, event.id)
            is ThemeSchemesEvent.ShowNotice -> showNotice(event.text, event.isError)
            ThemeSchemesEvent.DismissNotice -> local.update { it.copy(notice = null) }
        }
    }

    private fun snapshot(colors: ThemeColors, local: Local) = ThemeSchemesUiState(
        schemes = colors.schemes,
        activeId = colors.activeScheme()?.id,
        pasteOpen = local.pasteOpen,
        pasteText = local.pasteText,
        notice = local.notice,
        noticeIsError = local.noticeIsError,
        themeImportCelebrationId = local.celebrationId,
    )

    private fun importScheme(colors: ThemeColors, text: String, displayName: String?) {
        val parsed = ThemeSchemeCodec.parse(text, displayName).getOrElse { error ->
            // 留着粘贴的内容，关掉弹框后在页面上显示原因
            local.update { it.copy(pasteOpen = false, notice = error.message ?: "导入失败", noticeIsError = true) }
            return
        }
        if (saveAndActivate(colors, parsed)) {
            local.update { it.copy(celebrationId = it.celebrationId + 1) }
        }
    }

    /**
     * 导入 / 内置主题共用：已保存过的同款直接启用，没存过的入库并启用。
     * @return 是否真的保存或切换成功（存满且不是同款时返回 false）
     */
    private fun saveAndActivate(colors: ThemeColors, scheme: ThemeScheme): Boolean {
        val existing = colors.schemes.firstOrNull { it.name == scheme.name && it.isDark == scheme.isDark && it.colors == scheme.colors }
        if (existing != null) {
            settings.setThemeColors(colors.copy(source = ThemeColorSource.Imported, schemeId = existing.id))
            imported("已启用保存的主题「${existing.name}」")
            return true
        }
        if (colors.schemes.size >= ThemeScheme.MAX_SAVED) {
            showNotice("最多保存 ${ThemeScheme.MAX_SAVED} 套主题，请先删除一套", isError = true)
            return false
        }
        settings.setThemeColors(colors.copy(schemes = colors.schemes + scheme, source = ThemeColorSource.Imported, schemeId = scheme.id))
        imported("已导入并启用「${scheme.name}」")
        return true
    }

    private fun applyScheme(colors: ThemeColors, id: String) {
        val scheme = colors.schemes.firstOrNull { it.id == id } ?: return
        settings.setThemeColors(colors.copy(source = ThemeColorSource.Imported, schemeId = scheme.id))
        showNotice("已启用「${scheme.name}」")
    }

    private fun deleteScheme(colors: ThemeColors, id: String) {
        val scheme = colors.schemes.firstOrNull { it.id == id } ?: return
        val wasActive = colors.schemeId == id
        settings.setThemeColors(
            colors.copy(
                schemes = colors.schemes.filterNot { it.id == id },
                // 删掉的正好是在用的那套：退回预设颜色（normalized() 也会兜底）
                source = if (wasActive && colors.source == ThemeColorSource.Imported) ThemeColorSource.Preset else colors.source,
                schemeId = if (wasActive) null else colors.schemeId,
            )
        )
        showNotice("已删除「${scheme.name}」")
    }

    private fun imported(text: String) =
        local.update { it.copy(pasteOpen = false, pasteText = "", notice = text, noticeIsError = false) }

    private fun showNotice(text: String, isError: Boolean = false) =
        local.update { it.copy(notice = text, noticeIsError = isError) }
}
