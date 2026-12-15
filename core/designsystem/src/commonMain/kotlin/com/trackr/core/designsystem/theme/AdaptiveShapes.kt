/*
 * 配图/媒体容器统一圆角标准。
 *
 * 背景（2026-12-15 真机缺陷）：公告详情页头部横幅 694×91 只有约 47dp 高，外层容器先前
 * 固定用 24dp 圆角裁剪，几乎等于半高，把原图自带的圆角（约短边 21%）与蓝色描边切掉一圈。
 * 规则收敛为一条：**容器圆角 = min(24dp, 容器短边 × 15%)**，按最终绘制尺寸结算，
 * 用自定义 [CornerSize] 实现，画布尺寸变化（横竖屏、字号缩放、不同屏宽）时自动跟随。
 *
 * 使用范围：凡是「圆角会裁剪图片/位图/媒体内容」的容器都走 [adaptiveImageShape]；
 * 内容自带宽高留白的普通文本卡片继续用 M3 固定圆角（24dp 等），不受影响。
 * 15% 的来源：车来了公告横幅自带圆角约短边 21%，留出安全余量；对 1124×147 的横幅
 * 逐像素核对，裁剪掉的不透明像素为 0；超过 3:1 宽高比的动图（961×231）得到约 13.5dp 圆角。
 */
package com.trackr.core.designsystem.theme

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 配图容器圆角上限，与 M3 Expressive 卡片保持同一套 24dp 圆角语言 */
val AdaptiveImageMaxRadius: Dp = 24.dp

/**
 * 圆角允许占容器短边的最大比例。
 *
 * 必须小于原图自带宽高留白的圆角比例（公告横幅约 21%），否则会切到不透明像素。
 */
const val ADAPTIVE_IMAGE_SHORT_SIDE_FRACTION: Float = 0.15f

/**
 * 配图/媒体容器的统一圆角：`min(maxRadius, 短边 × shortSideFraction)`。
 *
 * @param maxRadius 圆角上限，默认 24dp；横幅约 47dp 高时受短边约束取约 7.4dp
 * @param shortSideFraction 短边占比，默认 15%；调用方一般不需要改
 */
fun adaptiveImageShape(
    maxRadius: Dp = AdaptiveImageMaxRadius,
    shortSideFraction: Float = ADAPTIVE_IMAGE_SHORT_SIDE_FRACTION
): RoundedCornerShape = RoundedCornerShape(AdaptiveImageCornerSize(maxRadius, shortSideFraction))

@Immutable
private data class AdaptiveImageCornerSize(
    private val maxRadius: Dp,
    private val shortSideFraction: Float
) : CornerSize {
    override fun toPx(shapeSize: Size, density: Density): Float = with(density) {
        minOf(maxRadius.toPx(), shapeSize.minDimension * shortSideFraction)
    }
}
