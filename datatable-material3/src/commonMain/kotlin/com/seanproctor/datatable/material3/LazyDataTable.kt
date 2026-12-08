package com.seanproctor.datatable.material3

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.seanproctor.datatable.BasicLazyDataTable
import com.seanproctor.datatable.DataTableState
import com.seanproctor.datatable.LazyDataColumn
import com.seanproctor.datatable.LazyDataTableScope
import com.seanproctor.datatable.rememberDataTableState

/**
 * A Material 3 data table that composes only the rows on screen. Use it instead of [DataTable]
 * for tables with many rows. See [BasicLazyDataTable] for how it differs from [DataTable]: columns
 * use [com.seanproctor.datatable.LazyTableColumnWidth], and rows are declared with
 * [LazyDataTableScope.rows] or [com.seanproctor.datatable.items].
 *
 * [com.seanproctor.datatable.PerRowWidthScope.textWidth] measures with
 * [MaterialTheme.typography]`.bodyMedium` by default, the style body cells use.
 */
@Composable
fun LazyDataTable(
    columns: List<LazyDataColumn>,
    modifier: Modifier = Modifier,
    state: DataTableState = rememberDataTableState(),
    separator: @Composable () -> Unit = { HorizontalDivider() },
    headerHeight: Dp = 56.dp,
    rowHeight: Dp = 52.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
    headerBackgroundColor: Color = Color.Unspecified,
    footerBackgroundColor: Color = Color.Unspecified,
    footer: (@Composable () -> Unit)? = null,
    sortColumnIndex: Int? = null,
    sortAscending: Boolean = true,
    logger: ((String) -> Unit)? = null,
    content: LazyDataTableScope.() -> Unit
) {
    BasicLazyDataTable(
        columns = columns,
        modifier = modifier,
        state = state,
        separator = separator,
        headerHeight = headerHeight,
        rowHeight = rowHeight,
        contentPadding = contentPadding,
        headerBackgroundColor = headerBackgroundColor,
        footerBackgroundColor = footerBackgroundColor,
        footer = footer,
        cellContentProvider = Material3CellContentProvider,
        cellTextStyle = MaterialTheme.typography.bodyMedium,
        sortColumnIndex = sortColumnIndex,
        sortAscending = sortAscending,
        logger = logger,
        content = content
    )
}
