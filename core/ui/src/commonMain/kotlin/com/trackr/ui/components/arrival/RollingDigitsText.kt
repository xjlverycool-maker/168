package com.trackr.ui.components.arrival

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.trackr.ui.animation.LocalAnimationEnabled

/**
 * 数字逐位差分滚动文本（借鉴即刻点赞动画的文字解剖思路，按 168 的 Compose 规范重写）：
 * 旧/新文本按「数字位从右对齐」比较，只给真正变化的位挂 [AnimatedContent]，
 * 未变化的数字位与单位、前缀、后缀完全静止，避免到站倒计时每次刷新整段都在动。
 *
 * - 无数字或非数字文本（如「到站了」「暂停运营」）自动降级为整段普通文本，不强行拆位。
 * - 读屏与语义树通过 [clearAndSetSemantics] 合并为完整字符串，不把单个数字位读碎。
 * - 受 [LocalAnimationEnabled] 门控；关闭动画时所有位瞬时落终态，不残留旧文案。
 */
@Composable
fun RollingDigitsText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    animationsEnabled: Boolean = LocalAnimationEnabled.current,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis
) {
    val fullText = text
    var lastText by remember { mutableStateOf(text) }
    var diff by remember { mutableStateOf(computeRollingDigitsDiff(text, text)) }
    // 在组合期推导差分：text 稳定期间 diff 不再重算，正在播放的位动画不会被打断；
    // 动画中途再次刷新时以「上一次目标 → 最新目标」重算，天然幂等收敛，无需奇偶计数防重。
    if (text != lastText) {
        diff = computeRollingDigitsDiff(lastText, text)
        lastText = text
    }

    Row(
        verticalAlignment = Alignment.Bottom,
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(fullText) }
    ) {
        if (diff.prefixChanged) {
            AnimatedSegment(diff.prefixOld, diff.prefixNew, style, color, animationsEnabled, maxLines, overflow)
        } else if (diff.prefixNew.isNotEmpty()) {
            PlainSegment(diff.prefixNew, style, color, maxLines, overflow)
        }

        diff.digits.forEach { slot ->
            // 用「从右往左位序」作稳定 key：进位/退位改变位数时，个位仍是同一个槽位，动画不会串位
            key(slot.indexFromRight) {
                val newChar = slot.newChar
                if (!slot.changed || !animationsEnabled) {
                    PlainSegment(newChar?.toString().orEmpty(), style, color, maxLines, overflow)
                } else {
                    AnimatedContent(
                        targetState = newChar,
                        transitionSpec = { digitTransition() },
                        label = "rolling_digit_${slot.indexFromRight}"
                    ) { current ->
                        PlainSegment(current?.toString().orEmpty(), style, color, maxLines, overflow)
                    }
                }
            }
        }

        if (diff.suffixChanged) {
            AnimatedSegment(diff.suffixOld, diff.suffixNew, style, color, animationsEnabled, maxLines, overflow)
        } else if (diff.suffixNew.isNotEmpty()) {
            PlainSegment(diff.suffixNew, style, color, maxLines, overflow)
        }
    }
}

@Composable
private fun PlainSegment(
    value: String,
    style: TextStyle,
    color: Color,
    maxLines: Int,
    overflow: TextOverflow,
    modifier: Modifier = Modifier
) {
    Text(
        text = value,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier
    )
}

@Composable
private fun AnimatedSegment(
    oldValue: String,
    newValue: String,
    style: TextStyle,
    color: Color,
    animationsEnabled: Boolean,
    maxLines: Int,
    overflow: TextOverflow
) {
    if (!animationsEnabled) {
        PlainSegment(newValue, style, color, maxLines, overflow)
        return
    }
    AnimatedContent(
        targetState = newValue,
        transitionSpec = { digitTransition() },
        label = "rolling_segment"
    ) { current ->
        PlainSegment(current, style, color, maxLines, overflow)
    }
}

private fun digitTransition() =
    (fadeIn(tween(180, easing = FastOutSlowInEasing)) +
        slideInVertically(tween(180, easing = FastOutSlowInEasing)) { it / 3 }) togetherWith
        (fadeOut(tween(120, easing = FastOutSlowInEasing)) +
            slideOutVertically(tween(120, easing = FastOutSlowInEasing)) { -it / 3 })

/** 一个数字位：从右往左索引保证「9 → 10」进位时个位对个位、十位新增 */
internal data class DigitSlot(
    val indexFromRight: Int,
    val oldChar: Char?,
    val newChar: Char?,
    val changed: Boolean
)

/** 数字差分结果：未变化的前后缀与数字位保持静止，仅 changed 位走动画 */
internal data class RollingDigitsDiff(
    val prefixOld: String,
    val prefixNew: String,
    val digits: List<DigitSlot>,
    val suffixOld: String,
    val suffixNew: String
) {
    val prefixChanged: Boolean get() = prefixOld != prefixNew
    val suffixChanged: Boolean get() = suffixOld != suffixNew
}

/** 纯函数：把旧/新文本拆成前缀、右对齐数字位、后缀；无数字时整段归入后缀 */
internal fun computeRollingDigitsDiff(oldText: String, newText: String): RollingDigitsDiff {
    val (oldPrefix, oldDigits, oldSuffix) = splitNumericPart(oldText)
    val (newPrefix, newDigits, newSuffix) = splitNumericPart(newText)
    // 任一侧没有数字（如「1 分钟 → 到站了」）时无法逐位对齐，整段作为一个过渡片段
    if (oldDigits.isEmpty() || newDigits.isEmpty()) {
        return RollingDigitsDiff("", "", emptyList(), oldText, newText)
    }
    val maxLen = maxOf(oldDigits.length, newDigits.length)
    val slots = buildList(maxLen) {
        for (indexFromRight in maxLen - 1 downTo 0) {
            val oldChar = oldDigits.getOrNull(oldDigits.length - 1 - indexFromRight)
            val newChar = newDigits.getOrNull(newDigits.length - 1 - indexFromRight)
            add(DigitSlot(indexFromRight, oldChar, newChar, oldChar != newChar))
        }
    }
    return RollingDigitsDiff(oldPrefix, newPrefix, slots, oldSuffix, newSuffix)
}

private fun splitNumericPart(value: String): Triple<String, String, String> {
    val first = value.indexOfFirst { it.isDigit() }
    if (first < 0) return Triple("", "", value)
    val last = value.indexOfLast { it.isDigit() }
    return Triple(
        value.substring(0, first),
        value.substring(first, last + 1),
        value.substring(last + 1)
    )
}
