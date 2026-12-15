package com.trackr.core.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.navigationevent.NavigationEvent
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.scene.Scene

/**
 * 页面转场，和第 16 步之前 `MainActivity` 里用户实际看到的一样：进栈、出栈、预测返回都是横向滑动 + 淡入淡出（300ms）。
 *
 * 旧代码里有一段「两个页签根页之间切换用 220ms 淡入淡出」的判断，但它用 `initialState.key is ScreenKey.Home`，
 * 而 Scene.key 是字符串 `"$key:${key::class}"`，判断永远为假，所以页签切换一直是滑动。第 16 步按「无用户可见变化」
 * 删掉这段死代码；以后要改成淡入淡出另开一步。
 */
object TrackrTransitions {
    private const val SLIDE_MILLIS = 300

    val push: AnimatedContentTransitionScope<Scene<NavKey>>.() -> ContentTransform = {
        (slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(SLIDE_MILLIS)) +
            fadeIn(animationSpec = tween(SLIDE_MILLIS))) togetherWith
            (slideOutHorizontally(targetOffsetX = { -it / 3 }, animationSpec = tween(SLIDE_MILLIS)) +
                fadeOut(animationSpec = tween(SLIDE_MILLIS)))
    }

    val pop: AnimatedContentTransitionScope<Scene<NavKey>>.() -> ContentTransform = {
        popSlide()
    }

    /**
     * 系统返回手势的跟手预览。Navigation3 1.2.0 的 `NavDisplay` 通过 NavigationEvent
     * （Android 上是 `OnBackInvokedCallback`）把侧滑进度 seek 进转场，第二个参数是系统给出的滑动边缘。
     *
     * - 开启：按 [NavigationEvent.EDGE_LEFT] / [NavigationEvent.EDGE_RIGHT] 让上一级页面从手指那一侧滑入，
     *   当前页反向滑出，松手前就能看到目标页（传统返回看不到）。
     * - 关闭：转场对 seek 进度不产生任何位移 / 透明度变化，侧滑时页面保持不动；松手完成后
     *   `NavDisplay` 自动切回 [pop]，仍走普通出栈动画。这样「关掉」只关掉实时预览，不关掉返回本身。
     */
    fun predictivePop(
        enabled: Boolean
    ): AnimatedContentTransitionScope<Scene<NavKey>>.(Int) -> ContentTransform = { swipeEdge ->
        if (!enabled) {
            stillSlide()
        } else when (swipeEdge) {
            NavigationEvent.EDGE_RIGHT -> predictiveSlide(fromRight = true)
            else -> predictiveSlide(fromRight = false) // EDGE_LEFT / EDGE_NONE 都从左侧进
        }
    }

    /** 兼容旧调用（默认开启预测预览） */
    val predictivePop: AnimatedContentTransitionScope<Scene<NavKey>>.(Int) -> ContentTransform =
        predictivePop(enabled = true)

    /** 预测返回：目标页从手指侧滑入，当前页往另一侧退出；全程可被手势进度 seek。 */
    private fun predictiveSlide(fromRight: Boolean): ContentTransform {
        val direction = if (fromRight) 1 else -1
        return slideInHorizontally(
            initialOffsetX = { fullWidth -> direction * fullWidth },
            animationSpec = tween(SLIDE_MILLIS)
        ) togetherWith slideOutHorizontally(
            targetOffsetX = { fullWidth -> -direction * fullWidth },
            animationSpec = tween(SLIDE_MILLIS)
        )
    }

    /** 关闭预测预览：seek 期间两层都停在原位（目标页在下方、被当前页完全盖住）。 */
    private fun stillSlide(): ContentTransform =
        slideInHorizontally(initialOffsetX = { 0 }, animationSpec = tween(SLIDE_MILLIS)) togetherWith
            slideOutHorizontally(targetOffsetX = { 0 }, animationSpec = tween(SLIDE_MILLIS))

    private fun popSlide(): ContentTransform =
        (slideInHorizontally(initialOffsetX = { -it / 3 }, animationSpec = tween(SLIDE_MILLIS)) +
            fadeIn(animationSpec = tween(SLIDE_MILLIS))) togetherWith
            (slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(SLIDE_MILLIS)) +
                fadeOut(animationSpec = tween(SLIDE_MILLIS)))
}
