package com.trackr.ui.screens.me

import com.trackr.core.model.ThemeColorSource
import com.trackr.core.model.ThemeRole
import com.trackr.core.model.ThemeScheme
import com.trackr.core.testing.FakeSettingsRepository
import com.trackr.core.testing.MainDispatcherHolder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ThemeSchemesViewModelTest {
    private val main = MainDispatcherHolder()
    @BeforeTest fun setUp() = main.install()
    @AfterTest fun tearDown() = main.reset()

    private fun json(name: String, dark: Boolean, primary: String = "B69AE0", background: String = "17121F") =
        """{"name":"$name","isDark":$dark,"colors":{"primary":"#$primary","background":"#$background"}}"""

    @Test
    fun importedSchemeIsSavedAndAppliedImmediately() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = ThemeSchemesViewModel(settings)
        vm.onEvent(ThemeSchemesEvent.FileLoaded(json("夜间", true), "夜间.json"))
        testScheduler.runCurrent()

        val colors = settings.themeColors.value
        assertEquals(1, colors.schemes.size)
        assertEquals("夜间", colors.schemes.first().name)
        assertTrue(colors.schemes.first().isDark)
        assertEquals(ThemeColorSource.Imported, colors.source)
        assertEquals(colors.schemes.first().id, colors.schemeId)
        assertEquals(colors.schemes.first().id, vm.uiState.value.activeId)
        assertFalse(vm.uiState.value.noticeIsError)
        assertTrue(vm.uiState.value.notice!!.contains("夜间"))
    }

    @Test
    fun pastingImportsAndClearsTheDraft() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = ThemeSchemesViewModel(settings)
        vm.onEvent(ThemeSchemesEvent.OpenPaste)
        vm.onEvent(ThemeSchemesEvent.PasteChanged(json("白天", false, "7952B8", "F8F5FC")))
        testScheduler.runCurrent()
        assertTrue(vm.uiState.value.pasteOpen)
        vm.onEvent(ThemeSchemesEvent.ImportPasted)
        testScheduler.runCurrent()

        assertEquals(1, settings.themeColors.value.schemes.size)
        assertEquals("白天", settings.themeColors.value.schemes.first().name)
        assertFalse(vm.uiState.value.pasteOpen)
        assertEquals("", vm.uiState.value.pasteText)
        assertFalse(settings.themeColors.value.schemes.first().isDark)
    }

    @Test
    fun sameSchemeIsNotSavedTwiceAndSwitchesBetweenSavedOnes() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = ThemeSchemesViewModel(settings)
        vm.onEvent(ThemeSchemesEvent.FileLoaded(json("夜间", true), null))
        val firstId = settings.themeColors.value.schemeId
        vm.onEvent(ThemeSchemesEvent.FileLoaded(json("夜间", true), null))
        assertEquals(1, settings.themeColors.value.schemes.size)
        assertEquals(firstId, settings.themeColors.value.schemeId)

        vm.onEvent(ThemeSchemesEvent.FileLoaded(json("白天", false), null))
        val second = settings.themeColors.value.schemes.first { it.name == "白天" }
        assertEquals(second.id, settings.themeColors.value.schemeId)

        vm.onEvent(ThemeSchemesEvent.Apply(firstId!!))
        testScheduler.runCurrent()
        assertEquals(firstId, settings.themeColors.value.schemeId)
        assertEquals(firstId, vm.uiState.value.activeId)
    }

    @Test
    fun deletingTheActiveSchemeFallsBackToPresetAndKeepsTheRest() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = ThemeSchemesViewModel(settings)
        vm.onEvent(ThemeSchemesEvent.FileLoaded(json("夜间", true), null))
        vm.onEvent(ThemeSchemesEvent.FileLoaded(json("白天", false), null))
        val night = settings.themeColors.value.schemes.first { it.name == "夜间" }
        // 后导入的「白天」是在用的那套；先切回「夜间」再删它
        vm.onEvent(ThemeSchemesEvent.Apply(night.id))

        vm.onEvent(ThemeSchemesEvent.Delete(night.id))
        testScheduler.runCurrent()

        val colors = settings.themeColors.value
        assertEquals(listOf("白天"), colors.schemes.map { it.name })
        assertEquals(ThemeColorSource.Preset, colors.source)
        assertNull(colors.schemeId)
        assertNull(vm.uiState.value.activeId)
    }

    @Test
    fun brokenFileKeepsLibraryUntouchedAndExplainsWhy() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = ThemeSchemesViewModel(settings)
        vm.onEvent(ThemeSchemesEvent.FileFailed("读取文件失败"))
        testScheduler.runCurrent()
        assertTrue(vm.uiState.value.noticeIsError)
        assertEquals("读取文件失败", vm.uiState.value.notice)

        vm.onEvent(ThemeSchemesEvent.FileLoaded("这不是主题文件", null))
        testScheduler.runCurrent()
        assertTrue(vm.uiState.value.noticeIsError)
        assertTrue(settings.themeColors.value.schemes.isEmpty())
        assertEquals(ThemeColorSource.Preset, settings.themeColors.value.source)

        vm.onEvent(ThemeSchemesEvent.DismissNotice)
        testScheduler.runCurrent()
        assertNull(vm.uiState.value.notice)
    }

    @Test
    fun libraryIsCappedAtTheMaximumNumberOfSchemes() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = ThemeSchemesViewModel(settings)
        repeat(ThemeScheme.MAX_SAVED) { index ->
            vm.onEvent(ThemeSchemesEvent.FileLoaded(json("方案$index", index % 2 == 0), null))
        }
        assertEquals(ThemeScheme.MAX_SAVED, settings.themeColors.value.schemes.size)

        vm.onEvent(ThemeSchemesEvent.FileLoaded(json("多出来的一套", true), null))
        testScheduler.runCurrent()
        assertEquals(ThemeScheme.MAX_SAVED, settings.themeColors.value.schemes.size)
        assertTrue(vm.uiState.value.noticeIsError)
        // 存满导致导入失败的那一次不算成功，不递增庆祝事件 ID
        assertEquals(ThemeScheme.MAX_SAVED.toLong(), vm.uiState.value.themeImportCelebrationId)
    }

    @Test
    fun addingBuiltInSchemeSavesItAndReusesAnIdenticalEntry() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = ThemeSchemesViewModel(settings)
        val night = ThemeScheme(
            id = "builtin-night",
            name = "夜间",
            isDark = true,
            colors = mapOf(
                ThemeRole.Primary.key to 0xFFB69AE0.toInt(),
                ThemeRole.Background.key to 0xFF17121F.toInt(),
            ),
        )
        vm.onEvent(ThemeSchemesEvent.AddBuiltIn(night))
        testScheduler.runCurrent()
        assertEquals(1, settings.themeColors.value.schemes.size)
        assertEquals(ThemeColorSource.Imported, settings.themeColors.value.source)
        assertEquals("builtin-night", settings.themeColors.value.schemeId)
        assertTrue(vm.uiState.value.notice!!.contains("夜间"))

        // 内容相同的另一条（比如之前从文件导入过同一套）：直接启用已有那条，不再新增
        vm.onEvent(ThemeSchemesEvent.AddBuiltIn(night.copy(id = "imported-copy")))
        testScheduler.runCurrent()
        assertEquals(1, settings.themeColors.value.schemes.size)
        assertEquals("builtin-night", settings.themeColors.value.schemeId)
    }

    @Test
    fun successfulImports_bumpThemeImportCelebrationId_andDecodeFailureDoesNot() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository()
        val vm = ThemeSchemesViewModel(settings)

        vm.onEvent(ThemeSchemesEvent.FileLoaded("这不是主题文件", null))
        testScheduler.runCurrent()
        assertTrue(vm.uiState.value.noticeIsError)
        assertEquals(0L, vm.uiState.value.themeImportCelebrationId)

        vm.onEvent(ThemeSchemesEvent.FileLoaded(json("夜间", true), "夜间.json"))
        testScheduler.runCurrent()
        assertEquals(1L, vm.uiState.value.themeImportCelebrationId)

        vm.onEvent(ThemeSchemesEvent.OpenPaste)
        vm.onEvent(ThemeSchemesEvent.PasteChanged(json("白天", false, "7952B8", "F8F5FC")))
        vm.onEvent(ThemeSchemesEvent.ImportPasted)
        testScheduler.runCurrent()
        assertEquals(2L, vm.uiState.value.themeImportCelebrationId)
    }

    @Test
    fun exportedFileNameDropsCharactersFilesystemsReject() {
        val scheme = ThemeScheme(id = "s", name = "a/b:c*d", isDark = false, colors = mapOf(ThemeRole.Primary.key to 0xFF000000.toInt()))
        assertEquals("a_b_c_d.json", scheme.exportFileName())
        assertEquals("theme.json", scheme.copy(name = "  ").exportFileName())
    }
}
