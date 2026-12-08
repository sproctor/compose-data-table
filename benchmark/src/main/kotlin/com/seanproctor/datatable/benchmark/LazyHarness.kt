package com.seanproctor.datatable.benchmark

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ParagraphIntrinsics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.resolveDefaults
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import com.seanproctor.datatable.BasicLazyDataTable
import com.seanproctor.datatable.DataTableState
import com.seanproctor.datatable.LazyDataColumn
import com.seanproctor.datatable.LazyDataTableScope
import com.seanproctor.datatable.LazyTableColumnWidth
import com.seanproctor.datatable.itemsIndexed
import com.seanproctor.datatable.material3.LazyDataTable

/** Column width strategy for [BasicLazyDataTable] benchmarks. */
enum class LazyWidthMode {
    /** Alternating Fixed(120.dp) and Flex(1f): no content measurement at all. */
    FixedFlex,

    /** Alternating Fixed(120.dp) and PerRow (text width of every row): content-fit widths. */
    PerRow,
}

/**
 * Single-line text widths for [LazyTableColumnWidth.PerRow] calculations, measured with
 * [ParagraphIntrinsics] (shaping only, no layout) and memoized per string. Usable outside
 * composition, which the JMH setup needs. A data class so it can be part of a `PerRow` key.
 */
data class TextWidths(
    val style: TextStyle,
    val density: Density = Density(1f),
    val fontFamilyResolver: FontFamily.Resolver = sharedFontFamilyResolver,
) {
    private val cache = HashMap<String, Dp>()

    fun of(text: String): Dp = cache.getOrPut(text) {
        val intrinsics = ParagraphIntrinsics(
            text = text,
            style = resolveDefaults(style, LayoutDirection.Ltr),
            annotations = emptyList(),
            density = density,
            fontFamilyResolver = fontFamilyResolver,
            placeholders = emptyList(),
            softWrap = false,
        )
        with(density) { ceil(intrinsics.maxIntrinsicWidth).toDp() }
    }

    override fun equals(other: Any?) = other is TextWidths && other.style == style && other.density == density
    override fun hashCode() = style.hashCode() * 31 + density.hashCode()

    companion object {
        private val sharedFontFamilyResolver by lazy { createFontFamilyResolver() }
    }
}

/** The style body cells are drawn in: `BasicText` default, or M3 `bodyMedium`. */
fun cellTextStyle(style: Style): TextStyle = when (style) {
    Style.Basic -> TextStyle.Default
    Style.Material3 -> Typography().bodyMedium
}

fun lazyBenchmarkColumns(
    count: Int,
    mode: LazyWidthMode,
    style: Style,
    records: List<Record>,
    onSort: ((Int, Boolean) -> Unit)? = null,
): List<LazyDataColumn> {
    val textWidths = TextWidths(cellTextStyle(style))
    return List(count) { column ->
    LazyDataColumn(
        alignment = if (column % 5 == 3) Alignment.CenterEnd else Alignment.CenterStart,
        width = when {
            column % 2 == 0 -> LazyTableColumnWidth.Fixed(120.dp)
            mode == LazyWidthMode.FixedFlex -> LazyTableColumnWidth.Flex(1f)
            else -> LazyTableColumnWidth.PerRow(key = listOf(records, textWidths)) { row ->
                textWidths.of(records[row].cellText(column))
            }
        },
        onSort = onSort,
    ) {
        CellText(style, "Column $column")
    }
    }
}

private val evenRow = Color.White
private val oddRow = Color(0xFFF5F5F5)

fun LazyDataTableScope.lazyBenchmarkRows(records: List<Record>, columnCount: Int, style: Style) {
    itemsIndexed(records, key = { _, record -> record.id }) { index, record ->
        backgroundColor = if (index % 2 == 0) evenRow else oddRow
        onClick = { }
        repeat(columnCount) { column ->
            cell { CellText(style, record.cellText(column)) }
        }
    }
}

/** Renders [BasicLazyDataTable] or the Material 3 [LazyDataTable] with the same settings as [BenchmarkTable]. */
@Composable
fun LazyBenchmarkTable(
    style: Style,
    columns: List<LazyDataColumn>,
    state: DataTableState,
    content: LazyDataTableScope.() -> Unit,
) {
    when (style) {
        Style.Basic -> BasicLazyDataTable(
            columns = columns,
            modifier = Modifier.fillMaxSize(),
            state = state,
            headerHeight = HEADER_HEIGHT,
            rowHeight = ROW_HEIGHT,
            content = content,
        )

        Style.Material3 -> MaterialTheme {
            LazyDataTable(
                columns = columns,
                modifier = Modifier.fillMaxSize(),
                state = state,
                headerHeight = HEADER_HEIGHT,
                rowHeight = ROW_HEIGHT,
                content = content,
            )
        }
    }
}
