/*
 * 公告正文表格卡片（M3 Expressive 原生渲染）。
 *
 * 背景：上海《多条线路冬至祭扫保障安排》在正文里插了一张「轨道交通站点 ↔ 对应墓园」
 * 2 列 × 18 行对照表。运营后台的富文本编辑器直接提供了表格工具，<table> 不会只出现一次，
 * 所以这里按通用表格渲染，而不是给上海写特例。
 *
 * 为什么不用 WebView：表格是正文的一部分，要和上下的段落卡片、图片卡片、来源落款保持
 * 同一种排版语言；原生渲染能跟随 M3 亮/暗主题与系统字号，也不需要加载整页 H5。
 *
 * 布局约定：
 * - 2 列（站点 | 墓园）：0.45 / 0.55 权重，右列文字稍长；3 列等分；
 * - 超过 3 列：不硬挤，外层 horizontalScroll 横向滚动，每列固定最小宽度；
 * - 所有单元格都不设 maxLines，长站名/多墓园名自动换行，绝不截断；
 * - 地铁/公交线路号（`2号线`、`11号线`、`23路`…）复用同一套高亮规则，用主题 primary 加粗，
 *   和「涉及线路」药丸同一套语义色；只加 SpanStyle，不改写原文。
 */
package com.trackr.feature.bus.notice

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.trackr.core.model.NoticeSection

/** 超过该列数改为横向滚动，避免每列被压成一两个字一行 */
private const val MAX_WEIGHTED_COLUMNS = 3

/** 横向滚动模式下每列的固定宽度：够放下「11号线上海赛车场站」这类最长单元格 */
private val SCROLL_COLUMN_WIDTH = 148.dp

/**
 * 原生表格卡片。
 *
 * @param table 由 [com.trackr.core.network.chelaile.NoticeArticleParser] 解析出的表格区块；
 *   行列可能不等长（直接构造的模型），渲染前统一补齐到最大列数
 */
@Composable
internal fun NoticeTableCard(
    table: NoticeSection.DataTable,
    modifier: Modifier = Modifier
) {
    val columns = remember(table) {
        maxOf(table.headers.size, table.rows.maxOfOrNull { it.size } ?: 0)
    }
    if (columns == 0) return

    val weights = remember(columns) {
        when (columns) {
            1 -> listOf(1f)
            2 -> listOf(0.45f, 0.55f)
            else -> List(columns) { 1f }
        }
    }
    val headers = remember(table, columns) { table.headers.padCells(columns) }
    val rows = remember(table, columns) { table.rows.map { it.padCells(columns) } }
    val scrollable = columns > MAX_WEIGHTED_COLUMNS

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        val tableModifier = if (scrollable) {
            Modifier.width(SCROLL_COLUMN_WIDTH * columns)
        } else {
            Modifier.fillMaxWidth()
        }
        val body: @Composable () -> Unit = {
            Column(tableModifier) {
                if (headers.isNotEmpty()) {
                    TableRow(
                        cells = headers,
                        weights = weights,
                        isHeader = true,
                        stripeIndex = -1
                    )
                }
                rows.forEachIndexed { index, row ->
                    // 表头与首行之间、以及数据行之间都画 0.5dp 细线
                    if (headers.isNotEmpty() || index > 0) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                    }
                    TableRow(
                        cells = row,
                        weights = weights,
                        isHeader = false,
                        stripeIndex = index
                    )
                }
            }
        }
        if (scrollable) {
            Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                body()
            }
        } else {
            body()
        }
    }
}

/**
 * 一行表格。
 *
 * @param isHeader true 时用 primaryContainer 底 + onPrimaryContainer 粗体；
 *   false 时偶数行 surfaceContainerLowest、奇数行 surfaceContainerLow 斑马纹
 * @param stripeIndex 数据行下标（0 起）；表头传 -1
 */
@Composable
private fun TableRow(
    cells: List<String>,
    weights: List<Float>,
    isHeader: Boolean,
    stripeIndex: Int
) {
    val colors = MaterialTheme.colorScheme
    val background = when {
        isHeader -> colors.primaryContainer
        stripeIndex % 2 == 0 -> colors.surfaceContainerLowest
        else -> colors.surfaceContainerLow
    }
    val textColor = if (isHeader) colors.onPrimaryContainer else colors.onSurface
    val style = if (isHeader) {
        MaterialTheme.typography.titleSmall
    } else {
        MaterialTheme.typography.bodyMedium
    }
    val highlight = colors.primary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(background)
    ) {
        cells.forEachIndexed { column, raw ->
            val text: AnnotatedString = if (isHeader) {
                AnnotatedString(raw)
            } else {
                highlightLineNumbers(raw, highlight)
            }
            Text(
                text = text,
                style = style,
                fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
                color = textColor,
                modifier = Modifier
                    .weight(weights.getOrElse(column) { 1f })
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
            if (column != cells.lastIndex) {
                // 列间竖向细分隔线：高度靠 Row 的 IntrinsicSize.Min 撑满整行
                Box(
                    modifier = Modifier
                        .width(0.5.dp)
                        .fillMaxHeight()
                        .background(colors.outlineVariant)
                )
            }
        }
    }
}

/** 单元格补齐到 [columns] 列：直接构造的模型可能少列，缺的列用空串占位保持对齐 */
private fun List<String>.padCells(columns: Int): List<String> =
    if (size >= columns) this else this + List(columns - size) { "" }

/**
 * 把单元格里的地铁/公交线路号（`2号线`、`11号线`、`23路`）标成主题 primary + 粗体。
 *
 * 只是加 [SpanStyle]，文本内容一个字符都不增删——复制、无障碍朗读与原文一致。
 * 正则与正文段落共用 [NOTICE_LINE_NUMBER_PATTERN]，避免表格和段落两套规则漂移。
 */
internal fun highlightLineNumbers(text: String, highlight: Color): AnnotatedString {
    val matches = NOTICE_LINE_NUMBER_PATTERN.findAll(text).toList()
    if (matches.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        var cursor = 0
        matches.forEach { match ->
            if (match.range.first > cursor) append(text.substring(cursor, match.range.first))
            withStyle(SpanStyle(color = highlight, fontWeight = FontWeight.Bold)) {
                append(match.value)
            }
            cursor = match.range.last + 1
        }
        if (cursor < text.length) append(text.substring(cursor))
    }
}
