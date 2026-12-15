package com.trackr.app

import com.trackr.core.testing.FakeSettingsRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLooper

/** 「我的」页改设置后，根壳要立刻把它传给两套 NavDisplay 的 predictivePop 过渡。 */
@RunWith(RobolectricTestRunner::class)
class PredictiveBackShellTest {

    @Test
    fun shellState_followsPredictiveBackSetting() {
        val settings = FakeSettingsRepository()
        val viewModel = AppShellViewModel(settings)

        assertTrue(viewModel.shell.value.predictiveBackGesture)

        settings.setPredictiveBackGesture(false)
        ShadowLooper.idleMainLooper()
        assertFalse(viewModel.shell.value.predictiveBackGesture)

        settings.setPredictiveBackGesture(true)
        ShadowLooper.idleMainLooper()
        assertTrue(viewModel.shell.value.predictiveBackGesture)
    }
}
