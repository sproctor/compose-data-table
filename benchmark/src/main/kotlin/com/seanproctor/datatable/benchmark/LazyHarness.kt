package com.seanproctor.datatable.benchmark

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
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

fun lazyBenchmarkColumns(
    count: Int,
    mode: LazyWidthMode,
    style: Style,
    records: List<Record>,
    onSort: ((Int, Boolean) -> Unit)? = null,
): List<LazyDataColumn> = List(count) { column ->
    LazyDataColumn(
        alignment = if (column % 5 == 3) Alignment.CenterEnd else Alignment.CenterStart,
        width = when {
            column % 2 == 0 -> LazyTableColumnWidth.Fixed(120.dp)
            mode == LazyWidthMode.FixedFlex -> LazyTableColumnWidth.Flex(1f)
            else -> LazyTableColumnWidth.PerRow(key = records) { row -> textWidth(records[row].cellText(column)) }
        },
        onSort = onSort,
    ) {
        CellText(style, "Column $column")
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
